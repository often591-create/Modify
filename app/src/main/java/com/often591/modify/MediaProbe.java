package com.often591.modify;

import android.media.MediaExtractor;
import android.media.MediaFormat;

/** Reads track facts from an already opened extractor so the UI only offers media conversions that can work. */
final class MediaProbe {
    static void fill(MediaExtractor extractor,FileDetector.Facts facts){
        // Older system encoders (seen on Android 8) omit the FLAC file header.
        facts.flac=android.os.Build.VERSION.SDK_INT>=29;
        for(int i=0;i<extractor.getTrackCount();i++){
            MediaFormat f=extractor.getTrackFormat(i);String mime=f.getString(MediaFormat.KEY_MIME);
            if(mime==null)continue;
            if(mime.startsWith("audio/")&&!facts.audio){
                facts.audio=true;facts.audioAac="audio/mp4a-latm".equals(mime);
                if(f.containsKey(MediaFormat.KEY_SAMPLE_RATE))facts.audioRate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            }
            if(mime.startsWith("video/")&&!facts.video){
                facts.video=true;
                facts.videoRemux="video/avc".equals(mime)||"video/hevc".equals(mime)||"video/mp4v-es".equals(mime);
            }
        }
    }
    private MediaProbe(){}
}
