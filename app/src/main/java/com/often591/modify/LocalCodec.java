package com.often591.modify;

import java.math.BigInteger;
import java.nio.*;
import java.nio.charset.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class LocalCodec {
    static final int MAX=16384;
    static String run(int mode,String input,int width,ZoneId zone)throws CharacterCodingException{
        if(input.length()>MAX)throw new IllegalArgumentException();
        ByteBuffer encoded=StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(input));
        byte[] raw=new byte[encoded.remaining()];encoded.get(raw);
        switch(mode){
            case 0:return integer(input.trim(),width);
            case 1:return time(input.trim(),zone);
            case 2:return Base64.getEncoder().encodeToString(raw);
            case 3:return decode(Base64.getDecoder().decode(input.replaceAll("[ \\t\\r\\n]","")));
            case 4:return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            case 5:return decode(Base64.getUrlDecoder().decode(input.trim()));
            case 6:return FileIntegrity.hex(raw);
            case 7:return decode(unhex(input.replaceAll("[ \\t\\r\\n]","")));
            case 8:return percent(raw);
            case 9:return unpercent(input);
            case 10:return points(input);
            case 11:return JsonLayout.apply(input,true);
            case 12:return JsonLayout.apply(input,false);
            case 13:case 14:
                try{return FileIntegrity.hex(java.security.MessageDigest.getInstance(mode==13?"SHA-256":"SHA-512").digest(raw));}
                catch(java.security.NoSuchAlgorithmException unavailable){throw new IllegalStateException(unavailable);}
            case 15:
                java.util.zip.CRC32 crc=new java.util.zip.CRC32();
                crc.update(raw);
                return String.format(Locale.ROOT,"%08x",crc.getValue());
            case 16:return java.text.Normalizer.normalize(input,java.text.Normalizer.Form.NFC);
            case 17:return java.text.Normalizer.normalize(input,java.text.Normalizer.Form.NFD);
            case 18:return java.text.Normalizer.normalize(input,java.text.Normalizer.Form.NFKC);
            case 19:return java.text.Normalizer.normalize(input,java.text.Normalizer.Form.NFKD);
            default:throw new IllegalArgumentException();
        }
    }
    static String decode(byte[] bytes)throws CharacterCodingException{
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }
    private static byte[] unhex(String value){
        if(value.length()%2!=0||!value.matches("[a-fA-F0-9]*"))throw new IllegalArgumentException();
        byte[] data=new byte[value.length()/2];
        for(int i=0;i<data.length;i++)data[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);
        return data;
    }
    static BigInteger bits(String raw,int width){
        if(width!=8&&width!=16&&width!=32&&width!=64)throw new IllegalArgumentException();
        String value=raw.toLowerCase(Locale.ROOT);
        boolean negative=value.startsWith("-");
        if(negative)value=value.substring(1);
        int radix=value.startsWith("0x")?16:value.startsWith("0b")?2:value.startsWith("0o")?8:10;
        if(radix!=10)value=value.substring(2);
        if(value.length()>64||!value.matches("[0-9a-f]+"))throw new IllegalArgumentException();
        BigInteger n=new BigInteger(value,radix),mod=BigInteger.ONE.shiftLeft(width);
        if(negative)n=n.negate();
        if(n.compareTo(mod)>=0||n.compareTo(mod.shiftRight(1).negate())<0)throw new IllegalArgumentException();
        return n.mod(mod);
    }
    static BigInteger editField(BigInteger word,int low,int high,int width,int operation){
        field(word,low,high,width);
        BigInteger mask=BigInteger.ONE.shiftLeft(high-low+1).subtract(BigInteger.ONE).shiftLeft(low);
        switch(operation){
            case 0:return word.xor(mask);
            case 1:return word.andNot(mask);
            case 2:return word.or(mask);
            default:throw new IllegalArgumentException();
        }
    }
    static BigInteger field(BigInteger word,int low,int high,int width){
        if(low<0||high<low||high>=width||width>64||word.signum()<0||word.bitLength()>width)
            throw new IllegalArgumentException();
        return word.shiftRight(low).and(BigInteger.ONE.shiftLeft(high-low+1).subtract(BigInteger.ONE));
    }
    static String integer(String raw,int width){
        BigInteger bits=bits(raw,width),mod=BigInteger.ONE.shiftLeft(width);
        String hex=bits.toString(16).toUpperCase(Locale.ROOT),binary=bits.toString(2);
        String zeros="0000000000000000000000000000000000000000000000000000000000000000";
        hex=zeros.substring(0,width/4-hex.length())+hex;
        binary=zeros.substring(0,width-binary.length())+binary;
        StringBuilder little=new StringBuilder();
        for(int i=hex.length();i>0;i-=2)little.append(hex,i-2,i);
        return "uint"+width+"  "+bits+"\nint"+width+"  "+(bits.testBit(width-1)?bits.subtract(mod):bits)
            +"\nHEX  0x"+hex+"\nLE  "+little+"\nOCT  0o"+bits.toString(8)+"\nBIN  0b"+binary+"\npopcount  "+bits.bitCount();
    }
    static String time(String input,ZoneId zone){
        Instant point;
        if(input.matches("-?[0-9]+(ms|s)")){
            boolean ms=input.endsWith("ms");
            long n=Long.parseLong(input.substring(0,input.length()-(ms?2:1)));
            point=ms?Instant.ofEpochMilli(n):Instant.ofEpochSecond(n);
        }else point=OffsetDateTime.parse(input).toInstant();
        if(point.getNano()%1000000!=0)throw new IllegalArgumentException();
        return "Unix ms  "+point.toEpochMilli()+"\nUnix s  "+
            java.math.BigDecimal.valueOf(point.toEpochMilli(),3).stripTrailingZeros().toPlainString()+
            "\nUTC  "+point+"\n"+zone+"  "+point.atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
    static String percent(byte[] data){
        StringBuilder text=new StringBuilder();
        String alphabet="0123456789ABCDEF";
        for(byte b:data){
            int v=b&255;
            if(v>='a'&&v<='z'||v>='A'&&v<='Z'||v>='0'&&v<='9'||"-._~".indexOf(v)>=0)text.append((char)v);
            else text.append('%').append(alphabet.charAt(v>>4)).append(alphabet.charAt(v&15));
        }
        return text.toString();
    }
    static String unpercent(String input)throws CharacterCodingException{
        byte[] raw=input.getBytes(StandardCharsets.UTF_8);
        int n=0;
        for(int i=0;i<raw.length;i++){
            if(raw[i]!='%'){raw[n++]=raw[i];continue;}
            if(i+2>=raw.length)throw new IllegalArgumentException();
            int high=Character.digit((char)raw[++i],16),low=Character.digit((char)raw[++i],16);
            if(high<0||low<0)throw new IllegalArgumentException();
            raw[n++]=(byte)(high*16+low);
        }
        return decode(Arrays.copyOf(raw,n));
    }
    static String points(String input){
        if(input.codePointCount(0,input.length())>1024)throw new IllegalArgumentException();
        StringBuilder out=new StringBuilder();
        for(int i=0;i<input.length();){
            int cp=input.codePointAt(i);i+=Character.charCount(cp);
            String symbol=new String(Character.toChars(cp));
            out.append(String.format(Locale.ROOT,"U+%04X",cp)).append("  ")
                .append(FileIntegrity.hex(symbol.getBytes(StandardCharsets.UTF_8))).append("  ")
                .append(Character.getName(cp)==null?"—":Character.getName(cp)).append('\n');
        }
        return out.toString();
    }
}
