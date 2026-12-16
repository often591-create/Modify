package com.often591.modify;

import java.util.*;
import java.util.regex.*;

/** Local literal search, never a user-supplied regular expression. */
final class SmartQuery {
    private static final Pattern TERM=Pattern.compile("(-?)(?:\"([^\"]+)\"|(\\S+))");
    private static final Pattern LIMIT=Pattern.compile("(mb|sdk|uid|perm)(>=|<=|=|>|<)([0-9]{1,10})");
    private final List<String> include=new ArrayList<>(),exclude=new ArrayList<>();
    private final List<Rule> rules=new ArrayList<>();
    private static class Rule{
        String key,op;
        long value;
        Rule(Matcher m){
            key=m.group(1);op=m.group(2);value=Long.parseLong(m.group(3));
            if(key.equals("mb"))value*=1048576L;
        }
        boolean accepts(long n){
            if(n<0)return false;
            switch(op){
                case ">":return n>value;
                case "<":return n<value;
                case ">=":return n>=value;
                case "<=":return n<=value;
                default:return n==value;
            }
        }
    }
    SmartQuery(String raw,boolean apps,boolean sizes){
        Matcher m=TERM.matcher(raw.trim().toLowerCase(Locale.ROOT));
        while(m.find()){
            String token=m.group(2)!=null?m.group(2):m.group(3);
            Matcher rule=LIMIT.matcher(token);
            if(m.group(1).isEmpty()&&m.group(2)==null&&rule.matches()&&(apps||sizes&&rule.group(1).equals("mb")))
                rules.add(new Rule(rule));
            else if(m.group(1).isEmpty())include.add(token);else exclude.add(token);
        }
    }
    boolean matches(String text,long bytes,int sdk,int uid,int permissions){
        for(Rule rule:rules){
            long value=rule.key.equals("mb")?bytes:rule.key.equals("sdk")?sdk:rule.key.equals("uid")?uid:permissions;
            if(!rule.accepts(value))return false;
        }
        if(include.isEmpty()&&exclude.isEmpty())return true;
        String lower=text.toLowerCase(Locale.ROOT);
        for(String word:include)if(!lower.contains(word))return false;
        for(String word:exclude)if(lower.contains(word))return false;
        return true;
    }
    boolean matches(String text){return matches(text,-1,-1,-1,-1);}
}
