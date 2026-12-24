package com.often591.modify;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.SystemClock;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Platform media conversion. WAV is decoded PCM; MP4/M4A preserve compatible encoded tracks. */
final class MediaConvert {
    private static final long LIMIT=ConvertPolicy.MAX_INPUT_BYTES,PCM_LIMIT=ConvertPolicy.MAX_PCM_BYTES;
    private static final int MAX_SAMPLE=16*1024*1024;
    static void convert(android.content.Context context,File source,File target,ConvertPolicy.Mode mode,AtomicBoolean cancel,
                        ConvertEngine.Progress progress)throws IOException{
        if(source.equals(target))throw new IOException("输入和输出不能相同");
        try{
            if(mode==ConvertPolicy.Mode.AUDIO_WAV)wav(source,target,LIMIT,cancel,progress);
            else if(mode.aac())aac(source,target,mode.kbps()*1000,cancel,progress);
            else if(mode==ConvertPolicy.Mode.AUDIO_FLAC)flac(source,target,cancel,progress);
            else if(mode==ConvertPolicy.Mode.VIDEO_720||mode==ConvertPolicy.Mode.VIDEO_480)
                VideoTools.compress(context,source,target,mode==ConvertPolicy.Mode.VIDEO_720?720:480,cancel,progress);
            else if(mode==ConvertPolicy.Mode.VIDEO_GIF||mode==ConvertPolicy.Mode.VIDEO_FRAMES)
                VideoTools.frames(source,target,mode==ConvertPolicy.Mode.VIDEO_GIF,cancel,progress);
            else remux(source,target,mode,cancel,progress);
        }catch(RuntimeException e){throw new IOException("设备媒体编解码器拒绝该格式："+e.getMessage(),e);}
        ExtendedConvert.check(cancel);
        if(target.length()<=0||target.length()>LIMIT)throw new IOException("媒体输出为空或超过安全上限");
        progress.update(1,1,"媒体转换完成");
    }
    private static long duration(MediaFormat f){
        return f.containsKey(MediaFormat.KEY_DURATION)?f.getLong(MediaFormat.KEY_DURATION):0;
    }
    private static void progress(ConvertEngine.Progress p,long current,long duration,String step){
        p.update(duration>0?(int)Math.max(0,Math.min(1000,current*1000d/duration)):0,duration>0?1000:-1,step);
    }
    private static void space(File output,long size)throws IOException{space(output,size,LIMIT);}
    private static void space(File output,long size,long limit)throws IOException{
        if(size<0||size>limit||output.getParentFile().getUsableSpace()<32L*1024*1024)
            throw new IOException("媒体输出超过 "+(limit>>30)+" GiB 或剩余空间不足");
    }
    private static void remux(File source,File target,ConvertPolicy.Mode mode,AtomicBoolean cancel,
                              ConvertEngine.Progress progress)throws IOException{
        MediaExtractor extractor=new MediaExtractor();MediaMuxer muxer=null;
        boolean started=false,completed=false;
        try{
            extractor.setDataSource(source.getAbsolutePath());
            int audio=-1,video=-1;
            for(int i=0;i<extractor.getTrackCount();i++){
                String mime=extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if(mime==null)continue;
                if(audio<0&&mime.startsWith("audio/"))audio=i;
                if(video<0&&mime.startsWith("video/"))video=i;
            }
            boolean audioOnly=mode==ConvertPolicy.Mode.AUDIO_M4A;
            if(audioOnly&&audio<0||!audioOnly&&video<0)throw new IOException("找不到目标音轨或视频轨");
            int[] tracks=audioOnly?new int[]{audio}:audio<0?new int[]{video}:new int[]{video,audio};
            muxer=new MediaMuxer(target.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            Map<Integer,Integer> outputTracks=new HashMap<>();long duration=0;
            for(int track:tracks){
                MediaFormat f=extractor.getTrackFormat(track);String mime=f.getString(MediaFormat.KEY_MIME);
                boolean supported="audio/mp4a-latm".equals(mime)||"video/avc".equals(mime)||"video/hevc".equals(mime)||"video/mp4v-es".equals(mime);
                if(!supported)throw new IOException("轨道 "+mime+" 不能无损封装为 MP4/M4A；需要另一个转码引擎");
                if(track==video&&f.containsKey(MediaFormat.KEY_ROTATION)){
                    int angle=f.getInteger(MediaFormat.KEY_ROTATION);
                    if(angle==0||angle==90||angle==180||angle==270)muxer.setOrientationHint(angle);
                }
                outputTracks.put(track,muxer.addTrack(f));extractor.selectTrack(track);duration=Math.max(duration,duration(f));
            }
            muxer.start();started=true;
            ByteBuffer buffer=ByteBuffer.allocateDirect(MAX_SAMPLE);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            long bytes=0,lastNotice=0;int samples=0;
            while(true){
                ExtendedConvert.check(cancel);
                int track=extractor.getSampleTrackIndex();if(track<0)break;
                Integer dest=outputTracks.get(track);
                if(dest==null)throw new IOException("媒体轨道映射错误");
                if((extractor.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)
                    throw new IOException("受保护媒体不能转换");
                buffer.clear();int n=extractor.readSampleData(buffer,0);
                if(n<0)break;
                if(n>MAX_SAMPLE||n>LIMIT-bytes)throw new IOException("媒体样本超过安全上限");
                long time=extractor.getSampleTime();if(time<0)throw new IOException("媒体时间戳无效");
                int flags=(extractor.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0;
                buffer.position(0);buffer.limit(n);info.set(0,n,time,flags);
                muxer.writeSampleData(dest,buffer,info);bytes+=n;samples++;
                if((samples&31)==0)space(target,Math.max(bytes,target.length()));
                long now=SystemClock.elapsedRealtime();
                if(now-lastNotice>=120){progress(progress,time,duration,"重新封装媒体轨道");lastNotice=now;}
                if(!extractor.advance())break;
            }
            if(samples==0)throw new IOException("媒体没有可转换的样本");
            ExtendedConvert.check(cancel);muxer.stop();started=false;completed=true;
        }finally{
            try{extractor.release();}finally{
                if(muxer!=null){if(started)try{muxer.stop();}catch(RuntimeException ignored){}muxer.release();}
                if(!completed)target.delete();
            }
        }
    }
    /** Any decodable audio → AAC-LC in M4A: decode to a private PCM WAV, then encode with the phone's AAC encoder. */
    private static void aac(File source,File target,int bitrate,AtomicBoolean cancel,
                            ConvertEngine.Progress progress)throws IOException{
        File pcm=File.createTempFile("modify-pcm-",".wav",target.getParentFile());
        MediaCodec encoder=null;MediaMuxer muxer=null;boolean started=false,muxing=false,completed=false;
        try{
            wav(source,pcm,PCM_LIMIT,cancel,(d,t,s)->progress.update(d/2,1000,"解码音频…"));
            int rate,channels;long dataBytes;
            try(RandomAccessFile in=new RandomAccessFile(pcm,"r")){
                byte[] h=new byte[44];in.readFully(h);
                channels=(h[22]&255)|(h[23]&255)<<8;
                rate=(h[24]&255)|(h[25]&255)<<8|(h[26]&255)<<16|(h[27]&255)<<24;
                dataBytes=in.length()-44;
            }
            int encodeRate=PcmMix.aacRate(rate);
            if(encodeRate<=0)throw new IOException("AAC 编码器不支持 "+rate+" Hz 采样率，请改用 WAV");
            int factor=rate/encodeRate; // 1, or an exact reduction such as 96000 → 48000
            MediaFormat format=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,encodeRate,channels);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE,android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE,bitrate);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,65536);
            encoder=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            encoder.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);encoder.start();started=true;
            muxer=new MediaMuxer(target.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track=-1;long read=0,written=0,fed=0,lastNotice=0;int frame=channels*2;
            boolean inputDone=false,outputDone=false;
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            long activity=SystemClock.elapsedRealtime();
            try(RandomAccessFile in=new RandomAccessFile(pcm,"r")){
                in.seek(44);byte[] block=new byte[8192*factor],reduced=new byte[8192];
                while(!outputDone){
                    ExtendedConvert.check(cancel);
                    if(SystemClock.elapsedRealtime()-activity>30000)throw new IOException("AAC 编码器 30 秒无进展");
                    if(!inputDone){
                        int index=encoder.dequeueInputBuffer(10000);
                        if(index>=0){
                            ByteBuffer buffer=encoder.getInputBuffer(index);if(buffer==null)throw new IOException("编码器输入缓冲区不可用");
                            buffer.clear();
                            int group=frame*factor;
                            int want=(int)Math.min(Math.min((long)buffer.capacity()*factor,block.length),dataBytes-read);
                            want-=want%group;
                            long pts=fed/frame*1000000L/encodeRate;
                            if(want<=0){encoder.queueInputBuffer(index,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}
                            else{
                                in.readFully(block,0,want);read+=want;
                                int n=factor==1?want:PcmMix.decimate(block,want,channels,factor,reduced);
                                buffer.put(factor==1?block:reduced,0,n);fed+=n;
                                encoder.queueInputBuffer(index,0,n,pts,0);
                            }
                            activity=SystemClock.elapsedRealtime();
                        }
                    }
                    int index=encoder.dequeueOutputBuffer(info,10000);
                    if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                        if(track>=0)throw new IOException("编码器输出格式重复变化");
                        track=muxer.addTrack(encoder.getOutputFormat());muxer.start();muxing=true;activity=SystemClock.elapsedRealtime();
                    }else if(index>=0){
                        try{
                            if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                                if(track<0)throw new IOException("编码器未给出输出格式");
                                ByteBuffer out=encoder.getOutputBuffer(index);
                                if(out==null)throw new IOException("编码器输出不可用");
                                out.position(info.offset);out.limit(info.offset+info.size);
                                muxer.writeSampleData(track,out,info);written+=info.size;space(target,written);
                            }
                            outputDone=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                        }finally{encoder.releaseOutputBuffer(index,false);}
                        activity=SystemClock.elapsedRealtime();
                    }
                    long now=SystemClock.elapsedRealtime();
                    if(now-lastNotice>=120&&dataBytes>0){progress.update((int)(500+500d*read/dataBytes),1000,"编码为 AAC");lastNotice=now;}
                }
            }
            if(written==0)throw new IOException("编码结果为空");
            ExtendedConvert.check(cancel);muxer.stop();muxing=false;completed=true;
        }catch(RuntimeException e){
            throw new IOException("设备 AAC 编码器拒绝该音频："+e.getMessage(),e);
        }finally{
            pcm.delete();
            if(encoder!=null){if(started)try{encoder.stop();}catch(RuntimeException ignored){}encoder.release();}
            if(muxer!=null){if(muxing)try{muxer.stop();}catch(RuntimeException ignored){}muxer.release();}
            if(!completed)target.delete();
        }
    }
    private static void wav(File source,File target,long limit,AtomicBoolean cancel,
                            ConvertEngine.Progress progress)throws IOException{
        MediaExtractor extractor=new MediaExtractor();MediaCodec decoder=null;
        boolean started=false,completed=false;
        try(RandomAccessFile output=new RandomAccessFile(target,"rw")){
            extractor.setDataSource(source.getAbsolutePath());int track=-1;
            for(int i=0;i<extractor.getTrackCount();i++){
                String mime=extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if(mime!=null&&mime.startsWith("audio/")){track=i;break;}
            }
            if(track<0)throw new IOException("文件没有音轨");
            MediaFormat input=extractor.getTrackFormat(track);String mime=input.getString(MediaFormat.KEY_MIME);
            if(mime==null)throw new IOException("音轨编码未知");
            extractor.selectTrack(track);
            output.setLength(0);output.write(new byte[44]);
            long duration=duration(input),bytes=0,lastNotice=0;
            int rate=input.getInteger(MediaFormat.KEY_SAMPLE_RATE),channels=input.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            boolean raw="audio/raw".equals(mime);
            if(raw){
                int encoding=input.containsKey(MediaFormat.KEY_PCM_ENCODING)?input.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
                validatePcm(rate,channels,encoding);
                ByteBuffer buffer=ByteBuffer.allocateDirect(MAX_SAMPLE);byte[] block=new byte[65536],mixed=new byte[65536];
                while(true){
                    ExtendedConvert.check(cancel);buffer.clear();int size=extractor.readSampleData(buffer,0);
                    if(size<0)break;
                    if(size>MAX_SAMPLE||size>limit-44-bytes)throw new IOException("PCM 数据过大");
                    if((extractor.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new IOException("受保护媒体不能转换");
                    buffer.position(0);buffer.limit(size);
                    bytes+=pcm(buffer,channels,block,mixed,output);space(target,bytes+44,limit);
                    long now=SystemClock.elapsedRealtime();
                    if(now-lastNotice>=120){progress(progress,extractor.getSampleTime(),duration,"读取 PCM 音频");lastNotice=now;}
                    if(!extractor.advance())break;
                }
            }else{
                decoder=MediaCodec.createDecoderByType(mime);
                input.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT);
                decoder.configure(input,null,null,0);decoder.start();started=true;
                MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
                boolean inputDone=false,outputDone=false,formatSeen=false;
                byte[] block=new byte[65536],mixed=new byte[65536];long activity=SystemClock.elapsedRealtime();
                while(!outputDone){
                    ExtendedConvert.check(cancel);
                    if(SystemClock.elapsedRealtime()-activity>30000)throw new IOException("音频解码器 30 秒无进展");
                    if(!inputDone){
                        int index=decoder.dequeueInputBuffer(10000);
                        if(index>=0){
                            ByteBuffer buffer=decoder.getInputBuffer(index);if(buffer==null)throw new IOException("解码器输入缓冲区不可用");
                            buffer.clear();int n=extractor.readSampleData(buffer,0);
                            if(n<0){decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}
                            else{
                                if(n>buffer.capacity()||(extractor.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_ENCRYPTED)!=0)throw new IOException("音轨样本过大或受保护");
                                long time=extractor.getSampleTime();if(time<0)throw new IOException("音轨时间戳无效");
                                decoder.queueInputBuffer(index,0,n,time,0);extractor.advance();
                            }
                            activity=SystemClock.elapsedRealtime();
                        }
                    }
                    int index=decoder.dequeueOutputBuffer(info,10000);
                    if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                        MediaFormat f=decoder.getOutputFormat();
                        int newRate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE),newChannels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        int encoding=f.containsKey(MediaFormat.KEY_PCM_ENCODING)?f.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
                        validatePcm(newRate,newChannels,encoding);
                        if(bytes>0&&(newRate!=rate||newChannels!=channels))throw new IOException("音轨中途改变采样率或声道");
                        rate=newRate;channels=newChannels;formatSeen=true;activity=SystemClock.elapsedRealtime();
                    }else if(index>=0){
                        try{
                            if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                                if(!formatSeen)throw new IOException("解码器未确认 PCM 格式");
                                if(info.size>limit-44-bytes)throw new IOException("解码后的音频超过 "+(limit>>30)+" GiB");
                                ByteBuffer buffer=decoder.getOutputBuffer(index);
                                if(buffer==null||info.offset<0||info.size<0||info.offset>buffer.capacity()-info.size)
                                    throw new IOException("解码器输出长度无效");
                                buffer.clear();buffer.position(info.offset);buffer.limit(info.offset+info.size);
                                bytes+=pcm(buffer,channels,block,mixed,output);space(target,bytes+44,limit);
                            }
                            outputDone=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                        }finally{decoder.releaseOutputBuffer(index,false);}
                        activity=SystemClock.elapsedRealtime();
                        if(activity-lastNotice>=120){progress(progress,info.presentationTimeUs,duration,"解码音频为 PCM WAV");lastNotice=activity;}
                    }
                }
            }
            validatePcm(rate,channels,AudioFormat.ENCODING_PCM_16BIT);
            channels=Math.min(channels,2); // surround is folded to stereo while writing
            if(bytes==0||bytes%(channels*2)!=0)throw new IOException("PCM 音频为空或不完整");
            ExtendedConvert.check(cancel);output.seek(0);
            output.writeBytes("RIFF");little(output,36+bytes,4);output.writeBytes("WAVEfmt ");
            little(output,16,4);little(output,1,2);little(output,channels,2);
            little(output,rate,4);little(output,(long)rate*channels*2,4);little(output,channels*2,2);little(output,16,2);
            output.writeBytes("data");little(output,bytes,4);completed=true;
        }finally{
            try{extractor.release();}finally{
                if(decoder!=null){if(started)try{decoder.stop();}catch(RuntimeException ignored){}decoder.release();}
                if(!completed)target.delete();
            }
        }
    }
    /** Decodes to a private PCM WAV, then encodes with the platform FLAC encoder, which emits a complete stream. */
    private static void flac(File source,File target,AtomicBoolean cancel,ConvertEngine.Progress progress)throws IOException{
        File pcm=File.createTempFile("modify-pcm-",".wav",target.getParentFile());
        MediaCodec encoder=null;boolean started=false,completed=false;
        try{
            wav(source,pcm,PCM_LIMIT,cancel,(d,t,s)->progress.update(d/2,1000,"解码音频…"));
            try(RandomAccessFile in=new RandomAccessFile(pcm,"r");OutputStream out=ExtendedConvert.boundedOutput(target)){
                byte[] h=new byte[44];in.readFully(h);
                int channels=(h[22]&255)|(h[23]&255)<<8;
                int rate=(h[24]&255)|(h[25]&255)<<8|(h[26]&255)<<16|(h[27]&255)<<24;
                long data=in.length()-44,read=0;int frame=channels*2;
                MediaFormat format=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC,rate,channels);
                format.setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL,5);
                format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,65536);
                encoder=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_FLAC);
                encoder.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);encoder.start();started=true;
                MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
                byte[] block=new byte[8192];boolean inputDone=false,outputDone=false,header=false;
                long activity=SystemClock.elapsedRealtime();
                while(!outputDone){
                    ExtendedConvert.check(cancel);
                    if(SystemClock.elapsedRealtime()-activity>30000)throw new IOException("FLAC 编码器 30 秒无进展");
                    if(!inputDone){
                        int index=encoder.dequeueInputBuffer(10000);
                        if(index>=0){
                            ByteBuffer buffer=encoder.getInputBuffer(index);if(buffer==null)throw new IOException("编码器输入缓冲区不可用");
                            buffer.clear();
                            int want=(int)Math.min(Math.min(buffer.capacity(),block.length),data-read);want-=want%frame;
                            long pts=read/frame*1000000L/rate;
                            if(want<=0){encoder.queueInputBuffer(index,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}
                            else{in.readFully(block,0,want);read+=want;buffer.put(block,0,want);encoder.queueInputBuffer(index,0,want,pts,0);}
                            activity=SystemClock.elapsedRealtime();
                        }
                    }
                    int index=encoder.dequeueOutputBuffer(info,10000);
                    if(index>=0){
                        try{
                            if(info.size>0){
                                ByteBuffer buffer=encoder.getOutputBuffer(index);if(buffer==null)throw new IOException("编码器输出缓冲区不可用");
                                buffer.position(info.offset);buffer.limit(info.offset+info.size);
                                byte[] bytes=new byte[info.size];buffer.get(bytes);
                                if(!header){
                                    if(bytes.length<4||bytes[0]!='f'||bytes[1]!='L'||bytes[2]!='a'||bytes[3]!='C')
                                        throw new IOException("这台手机的 FLAC 编码器没有输出文件头");
                                    header=true;
                                }
                                out.write(bytes);
                                progress.update(500+(int)(read*500/Math.max(1,data)),1000,"解码音频…");
                            }
                            outputDone=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                        }finally{encoder.releaseOutputBuffer(index,false);}
                        activity=SystemClock.elapsedRealtime();
                    }
                }
            }
            completed=true;
        }finally{
            pcm.delete();
            if(encoder!=null){if(started)try{encoder.stop();}catch(RuntimeException ignored){}encoder.release();}
            if(!completed)target.delete();
        }
    }
    private static void validatePcm(int rate,int channels,int encoding)throws IOException{
        if(rate<1000||rate>384000||channels<1||channels>PcmMix.MAX_CHANNELS||encoding!=AudioFormat.ENCODING_PCM_16BIT)
            throw new IOException("当前只支持 16 位 PCM、1–8 声道的音频");
    }
    /** Writes whole frames from {@code buffer}; 3–8 channels are folded to stereo. Returns bytes written. */
    private static long pcm(ByteBuffer buffer,int channels,byte[] block,byte[] mixed,RandomAccessFile output)throws IOException{
        int frame=channels*2,chunk=block.length/frame*frame;long written=0;
        if(buffer.remaining()%frame!=0)throw new IOException("PCM 数据不是完整的音频帧");
        while(buffer.hasRemaining()){
            int n=Math.min(chunk,buffer.remaining());buffer.get(block,0,n);
            if(channels<=2){output.write(block,0,n);written+=n;}
            else{int m=PcmMix.toStereo(block,n,channels,mixed);output.write(mixed,0,m);written+=m;}
        }
        return written;
    }
    private static void little(RandomAccessFile out,long value,int count)throws IOException{
        for(int i=0;i<count;i++)out.write((int)(value>>(8*i))&255);
    }
}
