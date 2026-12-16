package com.often591.modify;
public class AppMemoryPolicyTest {
    static int checks;
    static void check(boolean v){if(!v)throw new AssertionError("case "+checks);checks++;}
    static void refuse(String raw){try{AppMemoryPolicy.parse(raw,"com.example.app");throw new AssertionError("accepted "+raw);}
        catch(IllegalArgumentException|ArithmeticException expected){checks++;}}
    public static void main(String[] args){
        String h="** MEMINFO in pid 120 [com.example.app] **\n";
        String summary="TOTAL PSS: 100 TOTAL RSS: 200 TOTAL SWAP PSS: 0\n";
        AppMemoryPolicy.Sample one=AppMemoryPolicy.parse(h+"TOTAL 100 2 3 4 5\n"+summary,"com.example.app");
        check(one.totalKib==100&&one.processes.size()==1&&one.processes.get(0).pid==120);
        AppMemoryPolicy.Sample many=AppMemoryPolicy.parse(h+summary+
            "** MEMINFO in pid 121 [com.example.app:worker] **\nTOTAL PSS: 50\n"+
            "** MEMINFO in pid 122 [com.example.app2] **\nTOTAL PSS: 9999\n","com.example.app");
        check(many.totalKib==150&&many.processes.size()==2);
        check(AppMemoryPolicy.parse("No process found for: com.example.app","com.example.app").noProcess);
        check(AppMemoryPolicy.parse(h+"TOTAL 42 1 1","com.example.app").totalKib==42);
        refuse("");refuse(h);refuse(h+summary+"[输出已截断]");refuse(h+summary+"Error: denied");
        refuse(h+summary+summary);refuse(h+"TOTAL 90 2 3\n"+summary);refuse(h+summary+h+summary);
        refuse(h+summary+"No process found for: com.example.app");
        refuse("** MEMINFO in pid 5 [com.example.app2] **\nTOTAL PSS: 20");
        refuse(h+"TOTAL PSS: -1");refuse(h+"TOTAL PSS: 999999999999999999999999");
        refuse("** MEMINFO in pid bad [com.example.app] **\nTOTAL PSS: 12");
        System.out.println("AppMemoryPolicy: "+checks+" checks passed");
    }
}
