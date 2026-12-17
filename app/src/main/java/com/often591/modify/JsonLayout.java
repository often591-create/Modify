package com.often591.modify;

import java.util.regex.*;

/** Preserve tokens including escape sequences, duplicate keys, numeric precision and key order. */
final class JsonLayout {
    private static final Pattern ATOM=Pattern.compile("true|false|null|-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?");
    private final String input;
    private final StringBuilder out=new StringBuilder();
    private final boolean pretty;
    private int pos;
    private JsonLayout(String input,boolean pretty){this.input=input;this.pretty=pretty;}
    static final class Invalid extends IllegalArgumentException {
        final int offset;
        Invalid(int pos){this.offset=pos;}
    }
    static String apply(String text,boolean pretty){
        if(text.length()>LocalCodec.MAX)throw new Invalid(0);
        JsonLayout parser=new JsonLayout(text,pretty);parser.value(0);parser.space();
        if(parser.pos!=text.length())throw new Invalid(parser.pos);
        return parser.out.toString();
    }
    private void space(){while(pos<input.length()&&" \r\n\t".indexOf(input.charAt(pos))>=0)pos++;}
    private void newline(int depth){
        if(!pretty)return;
        if(out.length()>131072)throw new Invalid(pos);
        out.append('\n');for(int i=0;i<depth;i++)out.append("  ");
    }
    private boolean token(char c){
        if(pos>=input.length()||input.charAt(pos)!=c)return false;
        pos++;out.append(c);return true;
    }
    private void string(){
        if(!token('"'))throw new Invalid(pos);
        int start=pos;
        while(pos<input.length()){
            char ch=input.charAt(pos++);
            if(ch=='"'){out.append(input,start,pos);return;}
            if(ch<32)throw new Invalid(pos-1);
            if(ch=='\\'){
                if(pos>=input.length())throw new Invalid(pos);
                char esc=input.charAt(pos++);
                if(esc=='u'){
                    for(int i=0;i<4;i++){
                        if(pos>=input.length()||"0123456789ABCDEFabcdef".indexOf(input.charAt(pos))<0)throw new Invalid(pos);
                        pos++;
                    }
                }else if("\"\\/bfnrt".indexOf(esc)<0)throw new Invalid(pos-1);
            }
        }
        throw new Invalid(pos);
    }
    private void value(int depth){
        space();if(pos>=input.length()||depth>48)throw new Invalid(pos);
        char ch=input.charAt(pos);
        if(ch=='"'){string();return;}
        if(ch=='['||ch=='{'){
            token(ch);space();char end=ch=='['?']':'}';
            if(token(end))return;
            do{
                space();newline(depth+1);
                if(ch=='{'){
                    string();space();if(!token(':'))throw new Invalid(pos);
                    if(pretty)out.append(' ');
                }
                value(depth+1);space();
            }while(token(','));
            newline(depth);if(!token(end))throw new Invalid(pos);
            return;
        }
        Matcher atom=ATOM.matcher(input).region(pos,input.length());
        if(!atom.lookingAt())throw new Invalid(pos);
        out.append(atom.group());pos=atom.end();
    }
}
