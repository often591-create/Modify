package com.often591.modify;

public final class ConvertPolicyTest {
    private static int checks;
    private static void check(boolean ok){checks++;if(!ok)throw new AssertionError("check #"+checks);}
    private static void fail(Runnable r){checks++;try{r.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError("unsafe conversion accepted");}
    public static void main(String[] args){
        for(ConvertPolicy.Mode mode:ConvertPolicy.Mode.values()){
            check(ConvertPolicy.Mode.fromIndex(mode.ordinal())==mode);
            check(ConvertPolicy.filename(mode,1).endsWith(mode.suffix));
            check(!mode.mime.isEmpty());
            ConvertPolicy.validate(mode,1);
            fail(()->ConvertPolicy.validate(mode,0));
            fail(()->ConvertPolicy.validate(mode,33));
            if(!mode.multiple)fail(()->ConvertPolicy.validate(mode,2));
            else ConvertPolicy.validate(mode,32);
        }
        fail(()->ConvertPolicy.Mode.fromIndex(-1));
        fail(()->ConvertPolicy.Mode.fromIndex(100));
        fail(()->ConvertPolicy.sample(0,3));
        fail(()->ConvertPolicy.sample(-1,9));
        check(ConvertPolicy.sample(1000,1000)==1);
        int large=ConvertPolicy.sample(90000,90000);
        check(large>1);
        check(Math.ceil(90000d/large)*Math.ceil(90000d/large)<=ConvertPolicy.MAX_PIXELS);
        check(ConvertPolicy.sample(16000,1000)>=2);
        check(ConvertPolicy.MAX_INPUT_BYTES==1073741824L);
        check(ConvertPolicy.MAX_PAGES==100);
        // Exhaust all flag combinations, including cancellation after a successful save.
        for(int mask=0;mask<32;mask++){
            boolean requested=(mask&1)!=0, token=(mask&2)!=0, failed=(mask&4)!=0;
            boolean folder=(mask&8)!=0, target=(mask&16)!=0;
            boolean cancelled=ConvertPolicy.cancelledFailure(requested,token,failed);
            check(cancelled==(requested&&token&&failed));
            check(ConvertPolicy.discardable(folder,cancelled,target)==(folder&&target&&requested&&token&&failed));
        }
        long max=ConvertPolicy.MAX_INPUT_BYTES;
        check(ConvertPolicy.fitsInputChunk(0,65536,max));
        check(ConvertPolicy.fitsInputChunk(max-1,1,max));
        check(!ConvertPolicy.fitsInputChunk(max-1,2,max));
        check(!ConvertPolicy.fitsInputChunk(max,1,max));
        check(ConvertPolicy.fitsInputChunk(0,1,1));
        check(!ConvertPolicy.fitsInputChunk(0,2,1));
        check(!ConvertPolicy.fitsInputChunk(0,1,0));
        check(!ConvertPolicy.fitsInputChunk(0,0,max));
        check(!ConvertPolicy.fitsInputChunk(0,-1,max));
        check(!ConvertPolicy.fitsInputChunk(-1,1,max));
        check(!ConvertPolicy.fitsInputChunk(0,1,-1));
        check(!ConvertPolicy.fitsInputChunk(0,1,Long.MAX_VALUE));
        check(!ConvertPolicy.fitsInputChunk(Long.MAX_VALUE,1,max));
        check(ConvertPolicy.MAX_PCM_BYTES>ConvertPolicy.MAX_INPUT_BYTES&&ConvertPolicy.MAX_PCM_BYTES<0xFFFFFFFFL-44);
        ConvertPolicy.Report report=new ConvertPolicy.Report(4_000_000L,600_000L,1);
        check(report.inputBytes==4_000_000L&&report.outputBytes==600_000L&&report.items==1);
        fail(()->new ConvertPolicy.Report(-1,10,1));
        fail(()->new ConvertPolicy.Report(10,-1,1));
        fail(()->new ConvertPolicy.Report(10,10,0));
        fail(()->ConvertPolicy.exactBytes(-1));
        check("0 B".equals(ConvertPolicy.exactBytes(0)));
        check("493,568 B".equals(ConvertPolicy.exactBytes(493_568L)));
        check(ConvertPolicy.sizeDeltaPercent(0,100)==Integer.MIN_VALUE);
        check(ConvertPolicy.sizeDeltaPercent(100,-1)==Integer.MIN_VALUE);
        check(ConvertPolicy.sizeDeltaPercent(4_000_000L,600_000L)==-85);
        check(ConvertPolicy.sizeDeltaPercent(1000L,1000L)==0);
        check(ConvertPolicy.sizeDeltaPercent(1000L,1250L)==25);
        check("-85%".equals(ConvertPolicy.signedPercent(-85)));
        check("0%".equals(ConvertPolicy.signedPercent(0)));
        check("+25%".equals(ConvertPolicy.signedPercent(25)));
        check("".equals(ConvertPolicy.signedPercent(Integer.MIN_VALUE)));
        System.out.println("ConvertPolicyTest: "+checks+" checks passed");
    }
}
