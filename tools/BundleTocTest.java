package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** Synthetic wire-format tests independent of protobuf runtime and Android. */
public final class BundleTocTest {
    private static int checks;
    private static byte[] bytes(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }
    private static byte[] varint(long value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        do { int low = (int)(value & 127); value >>>= 7; out.write(low | (value == 0 ? 0 : 128)); } while(value != 0);
        return out.toByteArray();
    }
    private static byte[] number(int field,long value) { return bytes(varint((long)field << 3),varint(value)); }
    private static byte[] msg(int field,byte[] payload) { return bytes(varint(((long)field << 3)|2),varint(payload.length),payload); }
    private static byte[] text(int field,String value) { return msg(field,value.getBytes(StandardCharsets.UTF_8)); }
    private static byte[] apk(String path,String id,boolean master,byte[] targeting) {
        return bytes(msg(1,targeting),text(2,path),msg(3,bytes(text(1,id),number(2,master?1:0))));
    }
    private static byte[] base() { return apk("splits/base-master.apk","",true,new byte[0]); }
    private static byte[] module(String name,int delivery,byte[] targeting,String[] deps,byte[]... apks) {
        ByteArrayOutputStream metadata = new ByteArrayOutputStream();
        byte[] head=bytes(text(1,name),number(6,delivery),msg(5,targeting));metadata.write(head,0,head.length);
        for(String dep:deps){byte[] raw=text(4,dep);metadata.write(raw,0,raw.length);}
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] raw=msg(1,metadata.toByteArray());out.write(raw,0,raw.length);
        for(byte[] apk:apks){raw=msg(2,apk);out.write(raw,0,raw.length);}
        return out.toByteArray();
    }
    private static byte[] baseModule(byte[]... apks) { return module("base",1,new byte[0],new String[0],apks); }
    private static byte[] variant(int version,byte[] target,byte[]... modules) {
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] header=bytes(number(3,version),msg(1,target));out.write(header,0,header.length);
        for(byte[] module:modules){byte[] raw=msg(2,module);out.write(raw,0,raw.length);}return out.toByteArray();
    }
    private static byte[] toc(byte[]... variants) { ByteArrayOutputStream out=new ByteArrayOutputStream();for(byte[] v:variants){byte[] raw=msg(1,v);out.write(raw,0,raw.length);}return out.toByteArray(); }
    private static byte[] abi(int value,int...alternatives) {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        if(value!=0){byte[] raw=msg(1,number(1,value));out.write(raw,0,raw.length);}
        for(int alt:alternatives){byte[] raw=msg(2,number(1,alt));out.write(raw,0,raw.length);}return out.toByteArray();
    }
    private static byte[] sdk(int value,int... alternatives) {
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] raw=msg(1,msg(1,number(1,value)));out.write(raw,0,raw.length);
        for(int alt:alternatives){raw=msg(2,msg(1,number(1,alt)));out.write(raw,0,raw.length);}return out.toByteArray();
    }
    private static byte[] density(int value,int...alternatives) {
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] raw=msg(1,number(2,value));out.write(raw,0,raw.length);
        for(int alt:alternatives){raw=msg(2,number(2,alt));out.write(raw,0,raw.length);}return out.toByteArray();
    }
    private static Set<String> select(byte[] data)throws IOException { return BundleToc.select(data,35,420,new String[]{"arm64-v8a","armeabi-v7a"},new String[]{"zh-TW","en-US"},Collections.emptySet()); }
    private static void expect(byte[] data,String... paths)throws IOException {
        checks++;Set<String> result=select(data),expected=new HashSet<>(Arrays.asList(paths));
        if(!result.equals(expected))throw new AssertionError("expected "+expected+" got "+result);
    }
    private static void reject(byte[] data,String reason) {
        checks++;
        try { select(data); } catch(IOException expected) {
            if(!expected.getMessage().contains(reason))throw new AssertionError("wrong rejection: "+expected.getMessage());return;
        }
        throw new AssertionError("accepted unsafe toc: "+reason);
    }
    public static void main(String[] args)throws Exception {
        byte[] simple=toc(variant(0,new byte[0],baseModule(base())));
        expect(simple,"splits/base-master.apk");
        byte[] arm=apk("splits/base-arm64.apk","config.arm64_v8a",false,msg(1,abi(3,2,4)));
        byte[] arm32=apk("splits/base-arm32.apk","config.armeabi_v7a",false,msg(1,abi(2,3,4)));
        byte[] x86=apk("splits/base-x86.apk","config.x86",false,msg(1,abi(4,3,2)));
        expect(toc(variant(0,new byte[0],baseModule(base(),arm,arm32,x86))),"splits/base-master.apk","splits/base-arm64.apk");
        byte[] ld=apk("splits/base-xhdpi.apk","config.xhdpi",false,msg(4,density(320,480)));
        byte[] hd=apk("splits/base-xxhdpi.apk","config.xxhdpi",false,msg(4,density(480,320)));
        expect(toc(variant(0,new byte[0],baseModule(base(),ld,hd))),"splits/base-master.apk","splits/base-xxhdpi.apk");
        byte[] zh=apk("splits/base-zh.apk","config.zh",false,msg(3,text(1,"zh")));
        byte[] en=apk("splits/base-en.apk","config.en",false,msg(3,text(1,"en")));
        byte[] fr=apk("splits/base-fr.apk","config.fr",false,msg(3,text(1,"fr")));
        byte[] fallback=apk("splits/base-other.apk","config.other",false,msg(3,bytes(text(2,"zh"),text(2,"en"),text(2,"fr"))));
        expect(toc(variant(0,new byte[0],baseModule(base(),zh,en,fr,fallback))),"splits/base-master.apk","splits/base-zh.apk","splits/base-en.apk");
        byte[] partialFallback=apk("splits/base-other.apk","config.other",false,msg(3,text(2,"en")));
        expect(toc(variant(0,new byte[0],baseModule(base(),en,partialFallback))),"splits/base-master.apk","splits/base-en.apk","splits/base-other.apk");
        byte[] old=variant(1,msg(1,sdk(21,30)),baseModule(apk("old.apk","",true,new byte[0])));
        byte[] newer=variant(2,msg(1,sdk(30,21)),baseModule(apk("new.apk","",true,new byte[0])));
        expect(toc(old,newer),"new.apk");
        expect(toc(variant(1,new byte[0],baseModule(apk("low.apk","",true,new byte[0]))),variant(4,new byte[0],baseModule(apk("high.apk","",true,new byte[0])))),"high.apk");
        byte[] moduleFeature=module("feature",1,new byte[0],new String[0],apk("feature.apk","feature",true,new byte[0]));
        byte[] onDemand=module("optional",2,new byte[0],new String[0],apk("optional.apk","optional",true,new byte[0]));
        expect(toc(variant(0,new byte[0],baseModule(base()),moduleFeature,onDemand)),"splits/base-master.apk","feature.apk");
        byte[] needsOptional=module("feature",1,new byte[0],new String[]{"optional"},apk("feature.apk","feature",true,new byte[0]));
        expect(toc(variant(0,new byte[0],baseModule(base()),needsOptional,onDemand)),"splits/base-master.apk","feature.apk","optional.apk");
        byte[] featureTarget=msg(2,msg(1,text(1,"android.hardware.nfc")));
        byte[] conditional=module("nfc",1,featureTarget,new String[0],apk("nfc.apk","nfc",true,new byte[0]));
        expect(toc(variant(0,new byte[0],baseModule(base()),conditional)),"splits/base-master.apk");
        checks++;Set<String> conditionalResult=BundleToc.select(toc(variant(0,new byte[0],baseModule(base()),conditional)),35,420,new String[]{"arm64-v8a"},new String[]{"zh"},Collections.singleton("android.hardware.nfc"));
        if(!conditionalResult.contains("nfc.apk"))throw new AssertionError("matching conditional module omitted");
        byte[] standalone=bytes(text(2,"universal.apk"),msg(4,text(1,"base")));
        expect(toc(variant(0,new byte[0],baseModule(standalone))),"universal.apk");
        byte[] instant=bytes(text(2,"instant.apk"),msg(5,number(2,1)));
        expect(toc(variant(20,new byte[0],baseModule(instant)),variant(0,new byte[0],baseModule(base()))),"splits/base-master.apk");
        byte[] lowMulti=msg(4,bytes(msg(1,msg(1,number(1,2))),msg(2,bytes(msg(1,number(1,3)),msg(1,number(1,2))))));
        byte[] highMulti=msg(4,bytes(msg(1,bytes(msg(1,number(1,3)),msg(1,number(1,2)))),msg(2,msg(1,number(1,2)))));
        expect(toc(variant(1,lowMulti,baseModule(apk("multi-low.apk","",true,new byte[0]))),variant(2,highMulti,baseModule(apk("multi-high.apk","",true,new byte[0])))),"multi-high.apk");
        reject(bytes(simple,msg(3,new byte[0])),"资源包");
        reject(toc(variant(0,msg(6,number(1,1)),baseModule(base()))),"SDK Runtime");
        reject(toc(variant(0,msg(5,msg(1,number(1,9))),baseModule(base()))),"纹理");
        reject(toc(variant(0,new byte[0],baseModule(base(),apk("tcf.apk","tcf",false,msg(6,msg(1,number(1,9))))))),"纹理");
        reject(toc(variant(0,new byte[0],baseModule(base()),module("country",1,msg(3,text(1,"TW")),new String[0],apk("country.apk","country",true,new byte[0])))),"地区");
        reject(toc(variant(0,new byte[0],baseModule(base(),apk("tier.apk","tier",false,msg(9,msg(3,number(1,1))))))),"设备等级");
        reject(toc(variant(0,new byte[0],baseModule(base(),apk("new-rule.apk","rule",false,msg(12,new byte[0]))))),"不认识");
        reject(toc(variant(0,new byte[0],baseModule(base()),module("broken",1,new byte[0],new String[]{"missing"},apk("broken.apk","broken",true,new byte[0])))),"缺少依赖");
        reject(toc(variant(0,new byte[0],baseModule(base()),module("loop",1,new byte[0],new String[]{"loop"},apk("loop.apk","loop",true,new byte[0])))),"循环");
        reject(toc(variant(0,new byte[0],baseModule(apk("../escape.apk","",true,new byte[0])))),"路径");
        reject(toc(variant(0,new byte[0],baseModule(apk("/absolute.apk","",true,new byte[0])))),"路径");
        reject(toc(variant(0,new byte[0],baseModule(apk("dir\\escape.apk","",true,new byte[0])))),"路径");
        reject(toc(variant(0,new byte[0],baseModule(base(),apk("splits/base-master.apk","duplicate",false,new byte[0])))),"路径重复");
        reject(toc(variant(0,new byte[0],baseModule(base(),apk("second.apk","",true,new byte[0])))),"split ID");
        reject(toc(variant(0,new byte[0],baseModule(apk("config.apk","config.en",false,new byte[0])))),"主分包");
        reject(toc(variant(0,new byte[0],baseModule(base(),x86))),"缺少本机架构");
        reject(toc(variant(0,msg(1,sdk(40)),baseModule(base()))),"没有适合本机");
        reject(toc(variant(1,new byte[0],baseModule(base())),variant(1,new byte[0],baseModule(apk("other.apk","",true,new byte[0])))),"相同编号");
        reject(toc(variant(0,new byte[0],baseModule(base(),standalone))),"混用");
        reject(bytes(simple,msg(5,number(1,1))),"本地测试");
        reject(new byte[]{10,127},"长度越界");
        reject(new byte[]{8,(byte)128},"截断");
        reject(new byte[]{0},"字段编号");
        reject(bytes(varint(10),new byte[]{(byte)255,(byte)255,(byte)255,(byte)255,(byte)255,(byte)255,(byte)255,(byte)255,(byte)255,1}),"长度越界");
        reject(bytes(simple,msg(4,new byte[]{(byte)0xff})),"UTF-8");
        reject(toc(variant(0,new byte[0],baseModule(bytes(base(),text(2,"duplicate.apk"))))),"单值字段重复");
        byte[] tooManyFields=new byte[400002];for(int i=0;i<tooManyFields.length;i+=2){tooManyFields[i]=16;tooManyFields[i+1]=0;}
        reject(tooManyFields,"字段过多");
        Random random=new Random(591);
        for(int i=0;i<1000;i++){
            byte[] data=new byte[1+random.nextInt(100)];random.nextBytes(data);
            try{select(data);}catch(IOException expected){continue;}
            throw new AssertionError("random bytes unexpectedly formed a valid app set");
        }
        System.out.println("BundleToc: "+checks+" selection/rejection checks + 1000 malformed-input probes passed");
    }
}
