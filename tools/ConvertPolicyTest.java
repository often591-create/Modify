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
        // Cancelling must keep a file the user picked to overwrite until it is actually written.
        check(ConvertPolicy.discardable(0,false)&&ConvertPolicy.discardable(5000,true));
        check(!ConvertPolicy.discardable(5000,false)&&!ConvertPolicy.discardable(-1,false));
        check(ConvertPolicy.MAX_PCM_BYTES>ConvertPolicy.MAX_INPUT_BYTES&&ConvertPolicy.MAX_PCM_BYTES<0xFFFFFFFFL-44);
        System.out.println("ConvertPolicyTest: "+checks+" checks passed");
    }
}
