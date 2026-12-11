package com.often591.modify;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Bounded reader for bundletool's commands.proto / targeting.proto wire format.
 * Schema: https://github.com/google/bundletool/tree/master/src/main/proto
 * Selection follows the public SDK/ABI/density/language matcher semantics.
 * No arbitrary protobuf recursion, extraction paths, or unsupported targeting is trusted.
 */
final class BundleToc {
    private static final int MAX_TOC = 16 * 1024 * 1024;
    private static final int MAX_FIELDS = 200_000;
    private static final int MAX_APKS = 16_384;
    private static final int MAX_SELECTED = 1024;
    private static final String[] ABI_NAMES = {"", "armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64", "mips", "mips64", "riscv64"};
    private static final int[] DENSITIES = {0, 65535, 120, 160, 213, 240, 320, 480, 640};

    private BundleToc() {}
    static Set<String> select(byte[] toc, int sdk, int density, String[] abis,
                              String[] languages, Set<String> features) throws IOException {
        if (toc == null || toc.length == 0 || toc.length > MAX_TOC) throw bad("toc.pb 为空或过大");
        if (sdk < 1 || sdk > 10000 || density < 1 || density >= 65534)
            throw bad("无法取得有效的 Android 版本或屏幕密度");
        Device device = new Device(sdk, density, abis, languages, features);
        Msg root = new Msg(new Budget(toc), 0, toc.length, 0);
        root.only(1,2,3,4,5,6,7,8,9);
        if (root.has(3) || root.has(6)) throw bad("包含 Play Asset Delivery 资源包，当前无法保证离线完整安装");
        if (root.has(9)) throw bad("包含设备分组规则，当前无法安全选择安装文件");
        if (root.has(7)) throw bad("包含额外资源默认定向规则，当前不支持安全选择");
        Msg local = root.message(5);
        local.only(1,2);
        if (local.bool(1)) throw bad("这是 bundletool 本地测试包，需要额外的模块部署，当前不支持");
        if (root.has(4)) root.string(4, 255); // Validate UTF-8 even though APK manifests remain authoritative.
        Set<String> fused = new HashSet<>();
        for (Field field : root.list(8)) {
            Msg item = field.message(); item.only(1);
            String name = moduleName(item.string(1, 200));
            if (!fused.add(name)) throw bad("永久合并模块名称重复");
        }
        List<Field> variants = root.list(1);
        if (variants.isEmpty() || variants.size() > 512) throw bad("没有有效的 APK 变体，或变体数量过多");
        Msg selected = null; long selectedNumber = -1;
        Set<Long> matchingNumbers = new HashSet<>();
        int totalApks = 0;
        for (Field variantField : variants) {
            Msg variant = variantField.message(); variant.only(1,2,3,4);
            List<Field> modules = variant.list(2);
            if (modules.isEmpty() || modules.size() > 256) throw bad("APK 变体没有模块，或模块数量过多");
            boolean instantOnly = true; int count = 0;
            for (Field moduleField : modules) {
                Msg module = moduleField.message(); module.only(1,2);
                for (Field apkField : module.list(2)) {
                    Msg apk = apkField.message();
                    count++; totalApks++;
                    if (!apk.has(5)) instantOnly = false;
                    if (totalApks > MAX_APKS) throw bad("APK 描述数量过多");
                }
            }
            if (count == 0) throw bad("APK 变体没有安装文件");
            if (instantOnly) continue; // An instant-app variant is not a persistent installation.
            if (!matchVariant(variant.message(1), device)) continue;
            long number = variant.number(3, 0xffffffffL);
            if (!matchingNumbers.add(number)) throw bad("多个适用变体使用相同编号，无法安全决定安装组合");
            if (selected == null || number > selectedNumber) { selected = variant; selectedNumber = number; }
        }
        if (selected == null) throw bad("没有适合本机 Android 版本、CPU 架构和屏幕密度的 APK 变体");
        return selectModules(selected, fused, device);
    }

    private static final class Device {
        final int sdk, density;
        final List<Integer> abiOrder = new ArrayList<>();
        final Set<Integer> abiSet = new HashSet<>();
        final Set<String> languages = new HashSet<>();
        final Set<String> features;
        Device(int sdk, int density, String[] abis, String[] locales, Set<String> features) throws IOException {
            this.sdk = sdk; this.density = density;
            if (abis == null || abis.length == 0 || abis.length > 32) throw bad("无法取得 CPU 架构列表");
            for (String abi : abis) {
                int found = -1;
                for (int i=1;i<ABI_NAMES.length;i++) if (ABI_NAMES[i].equals(abi)) { found=i; break; }
                if (found < 0) throw bad("无法识别设备架构：" + abi);
                if (abiSet.add(found)) abiOrder.add(found);
            }
            if (locales == null || locales.length == 0 || locales.length > 128) throw bad("无法取得设备语言列表");
            for (String locale : locales) {
                if (locale == null || locale.length() > 100) throw bad("设备语言信息无效");
                String language = Locale.forLanguageTag(locale.replace('_','-')).getLanguage();
                if (language.isEmpty()) throw bad("无法识别设备语言：" + locale);
                languages.add(legacyLanguage(language));
            }
            if (features == null || features.size() > 10000) throw bad("设备功能信息不完整");
            this.features = new HashSet<>(features);
        }
    }
    private static boolean matchVariant(Msg target, Device device) throws IOException {
        target.only(1,2,3,4,5,6);
        if (!target.message(5).empty()) throw bad("包含纹理压缩格式定向，需要专门的 GPU 适配，当前不支持");
        Msg runtime = target.message(6); runtime.only(1);
        if (runtime.bool(1)) throw bad("包含 SDK Runtime 变体，当前不支持部署运行时 SDK");
        // Evaluate every dimension so unsupported metadata cannot hide behind a false dimension.
        boolean sdk = matchSdk(target.message(1), device.sdk);
        boolean abi = matchAbi(target.message(2), device);
        boolean density = matchDensity(target.message(3), device.density);
        boolean multi = matchMultiAbi(target.message(4), device);
        return sdk && abi && density && multi;
    }
    private static boolean matchApk(Msg target, Device device) throws IOException {
        target.only(1,3,4,5,6,7,8,9,10,11);
        if (!target.message(6).empty()) throw bad("APK 包含纹理压缩格式定向，当前不支持");
        if (target.has(9) || target.has(10) || target.has(11))
            throw bad("APK 包含设备等级、地区或设备分组规则，当前不能安全选择");
        Msg sanitizers = target.message(8); sanitizers.only(1);
        for (Field f : sanitizers.list(1)) {
            Msg sanitizer = f.message(); sanitizer.only(1);
            if (sanitizer.number(1, 255) != 0) throw bad("APK 需要特殊 Sanitizer 运行环境，当前不支持");
        }
        boolean abi = matchAbi(target.message(1), device);
        boolean language = matchLanguage(target.message(3), device.languages);
        boolean density = matchDensity(target.message(4), device.density);
        boolean sdk = matchSdk(target.message(5), device.sdk);
        boolean multi = matchMultiAbi(target.message(7), device);
        return abi && language && density && sdk && multi;
    }
    private static boolean matchSdk(Msg targeting, int sdk) throws IOException {
        targeting.only(1,2);
        if (targeting.list(1).size() > 1) throw bad("SDK 定向包含多个最小版本");
        int minimum = targeting.has(1) ? sdkValue(targeting.list(1).get(0).message()) : 0;
        if (minimum > sdk) return false;
        for (Field f : targeting.list(2)) {
            int alternative = sdkValue(f.message());
            if (alternative <= sdk && alternative > minimum) return false;
        }
        return true;
    }
    private static int sdkValue(Msg sdk) throws IOException {
        sdk.only(1); Msg min=sdk.message(1); min.only(1);
        return (int)min.number(1,10000);
    }
    private static Set<Integer> abiValues(Msg targeting, int field) throws IOException {
        Set<Integer> result=new LinkedHashSet<>();
        for (Field f:targeting.list(field)) {
            Msg abi=f.message(); abi.only(1); int value=(int)abi.number(1,ABI_NAMES.length-1);
            if(value==0 || !result.add(value))throw bad("CPU 架构定向无效或重复");
        }
        return result;
    }
    private static boolean matchAbi(Msg targeting, Device device) throws IOException {
        targeting.only(1,2);
        Set<Integer> values=abiValues(targeting,1), alternatives=abiValues(targeting,2);
        exclusive(values,alternatives,"CPU 架构");
        if(values.isEmpty() && alternatives.isEmpty())return true;
        for(int abi:device.abiOrder){if(values.contains(abi))return true;if(alternatives.contains(abi))return false;}
        return values.isEmpty();
    }
    private static List<Set<Integer>> multiValues(Msg targeting,int field)throws IOException{
        List<Set<Integer>> result=new ArrayList<>();
        for(Field f:targeting.list(field)){
            Msg multi=f.message();multi.only(1);
            Set<Integer> set=abiValues(multi,1);
            if(set.isEmpty() || result.contains(set))throw bad("多架构定向为空或重复");
            result.add(set);
        }
        return result;
    }
    private static boolean matchMultiAbi(Msg targeting,Device device)throws IOException{
        targeting.only(1,2);
        List<Set<Integer>> values=multiValues(targeting,1), alternatives=multiValues(targeting,2);
        if(values.isEmpty() && alternatives.isEmpty())return true;
        for(Set<Integer> a:values)if(alternatives.contains(a))throw bad("多架构定向与备选重复");
        boolean contained=false;for(Set<Integer> a:values)if(device.abiSet.containsAll(a))contained=true;
        if(!contained)return false;
        for(Set<Integer> a:alternatives){
            if(!device.abiSet.containsAll(a))continue;
            boolean better=true;for(Set<Integer> v:values)if(compareMulti(a,v)<=0)better=false;
            if(better)return false;
        }
        return true;
    }
    private static int compareMulti(Set<Integer>a,Set<Integer>b){
        List<Integer>x=new ArrayList<>(a),y=new ArrayList<>(b);
        x.sort(Collections.reverseOrder());y.sort(Collections.reverseOrder());
        for(int i=0;i<Math.min(x.size(),y.size());i++)if(!x.get(i).equals(y.get(i)))return Integer.compare(x.get(i),y.get(i));
        return Integer.compare(x.size(),y.size());
    }
    private static Set<Integer> densityValues(Msg targeting,int field)throws IOException{
        Set<Integer> values=new LinkedHashSet<>();
        for(Field f:targeting.list(field)){
            Msg density=f.message();density.only(1,2);
            if(density.has(1) && density.has(2))throw bad("密度同时使用别名和数值");
            int value=density.has(2)?(int)density.number(2,65535):DENSITIES[(int)density.number(1,DENSITIES.length-1)];
            if(!values.add(value))throw bad("屏幕密度定向重复");
        }
        return values;
    }
    private static boolean matchDensity(Msg targeting,int desired)throws IOException{
        targeting.only(1,2);Set<Integer> values=densityValues(targeting,1), alternatives=densityValues(targeting,2);
        exclusive(values,alternatives,"屏幕密度");
        if(values.isEmpty()&&alternatives.isEmpty())return true;
        Set<Integer> all=new LinkedHashSet<>(values);all.addAll(alternatives);
        Integer best=null;for(int candidate:all)if(best==null || betterDensity(candidate,best,desired))best=candidate;
        return values.contains(best);
    }
    /** Android resource scaling gives downscaling twice the preference of upscaling. */
    private static boolean betterDensity(int candidate,int old,int desired){
        if(candidate==old)return false;
        if(candidate==65534)return true;if(old==65534)return false;
        int low=Math.min(candidate,old), high=Math.max(candidate,old), preferred;
        if(desired>=high)preferred=high;
        else if(desired<=low)preferred=low;
        else preferred=((2L*low-desired)*high>(long)desired*desired)?low:high;
        return candidate==preferred;
    }
    private static Set<String> languageValues(Msg targeting,int field)throws IOException{
        Set<String> values=new HashSet<>();
        for(Field f:targeting.list(field)){
            String value=f.string(3).toLowerCase(Locale.ROOT);
            if(!value.matches("[a-z]{2,3}"))throw bad("语言定向格式不受支持");
            values.add(legacyLanguage(value));
        }
        return values;
    }
    private static String legacyLanguage(String value){
        if(value.equals("he"))return "iw";if(value.equals("id"))return "in";if(value.equals("yi"))return "ji";return value;
    }
    private static boolean matchLanguage(Msg targeting,Set<String> deviceLanguages)throws IOException{
        targeting.only(1,2);Set<String> values=languageValues(targeting,1),alternatives=languageValues(targeting,2);
        exclusive(values,alternatives,"语言");
        if(values.isEmpty()&&alternatives.isEmpty())return true;
        if(!values.isEmpty()){for(String language:deviceLanguages)if(values.contains(language))return true;return false;}
        return !alternatives.containsAll(deviceLanguages);
    }
    private static <T> void exclusive(Set<T> values,Set<T> alternatives,String name)throws IOException{
        for(T value:values)if(alternatives.contains(value))throw bad(name+"目标与备选重复");
    }

    private static final class ModuleInfo {
        final String name;
        final List<String> dependencies=new ArrayList<>();
        final List<Msg> descriptions=new ArrayList<>();
        final boolean installTime, compatible;
        ModuleInfo(Msg set,Device device)throws IOException{
            set.only(1,2);Msg metadata=set.message(1);metadata.only(1,2,3,4,5,6,7,8,9);
            name=moduleName(metadata.string(1,200));
            if(metadata.has(8)||metadata.has(9)||metadata.number(7,3)==3)throw bad("模块 "+name+" 依赖运行时 SDK，当前不支持");
            if(metadata.number(7,3)==2)throw bad("模块 "+name+" 是机器学习资源模块，当前不支持");
            int delivery=(int)metadata.number(6,3);
            if(delivery==3)throw bad("模块 "+name+" 使用快速跟随资源交付，当前不支持");
            installTime=delivery==1 || delivery==0&&!metadata.bool(2);
            compatible=matchModule(metadata.message(5),device);
            for(Field f:metadata.list(4)){
                String dependency=moduleName(f.string(200));
                if(dependencies.contains(dependency))throw bad("模块依赖重复："+name);
                dependencies.add(dependency);
            }
            for(Field f:set.list(2))descriptions.add(f.message());
            if(descriptions.isEmpty())throw bad("模块没有 APK："+name);
        }
    }
    private static boolean matchModule(Msg targeting,Device device)throws IOException{
        targeting.only(1,2,3,5);
        if(targeting.has(3)||targeting.has(5))throw bad("条件模块包含地区或设备分组规则，当前不能安全选择");
        boolean compatible=matchSdk(targeting.message(1),device.sdk);
        for(Field field:targeting.list(2)){
            Msg featureTarget=field.message();featureTarget.only(1);Msg feature=featureTarget.message(1);feature.only(1,2);
            String name=feature.string(1,255);if(name.isEmpty())throw bad("条件模块缺少设备功能名称");
            long required=feature.number(2,Integer.MAX_VALUE);
            if(name.equals("android.hardware.opengles.version")){
                Long gl=featureVersion(device.features,"reqGlEsVersion");
                if(gl==null)throw bad("条件模块需要 OpenGL 版本，但设备未提供该信息");
                compatible &= gl>=required;
            }else{
                boolean present=device.features.contains(name);
                if(required>0 && present){
                    Long version=featureVersion(device.features,name);
                    if(version==null)throw bad("条件模块需要功能版本信息："+name);
                    present=version>=required;
                }
                compatible &= present;
            }
        }
        return compatible;
    }
    private static Long featureVersion(Set<String>features,String name)throws IOException{
        Long value=null;
        for(String item:features)if(item!=null && item.startsWith(name+"=")){
            long parsed;
            try{parsed=Long.decode(item.substring(name.length()+1));}catch(NumberFormatException e){throw bad("设备功能版本格式错误："+name);}
            if(parsed<0||parsed>Integer.MAX_VALUE||value!=null&&value!=parsed)throw bad("设备功能版本无效或重复："+name);
            value=parsed;
        }
        return value;
    }
    private static Set<String> selectModules(Msg variant,Set<String>fused,Device device)throws IOException{
        Map<String,ModuleInfo>modules=new LinkedHashMap<>();
        for(Field field:variant.list(2)){
            ModuleInfo module=new ModuleInfo(field.message(),device);
            if(modules.put(module.name,module)!=null)throw bad("模块名称重复："+module.name);
        }
        ModuleInfo base=modules.get("base");
        if(base==null||!base.compatible||!base.installTime)throw bad("缺少适用的安装时 base 模块");
        Set<String>selectedModules=new LinkedHashSet<>(),visiting=new HashSet<>();
        include("base",modules,fused,selectedModules,visiting);
        for(ModuleInfo module:modules.values())if(module.installTime&&module.compatible)
            include(module.name,modules,fused,selectedModules,visiting);
        Set<String>paths=new LinkedHashSet<>(),allPaths=new HashSet<>(),splitIds=new HashSet<>();
        int standaloneCount=0,splitCount=0;
        Set<String>standaloneFused=new HashSet<>();
        for(ModuleInfo module:modules.values()){
            boolean selected=selectedModules.contains(module.name);
            int masters=0,matching=0;boolean needAbi=false,gotAbi=false,needDensity=false,gotDensity=false,needMulti=false,gotMulti=false;
            for(Msg description:module.descriptions){
                description.only(1,2,3,4,5,6,7,8,9,10);
                String path=path(description.string(2,1024));
                if(!allPaths.add(path))throw bad("同一变体的 APK 路径重复："+path);
                if(!selected)continue;
                int kind=0;
                for(int i=3;i<=9;i++)if(description.has(i)){if(kind!=0)throw bad("APK 类型重复："+path);kind=i;}
                if(kind!=3&&kind!=4)throw bad("包含即时应用、系统镜像、APEX 或资源型 APK，当前不能安装："+path);
                Msg target=description.message(1);
                needAbi |= !target.message(1).empty();needDensity |= !target.message(4).empty();needMulti |= !target.message(7).empty();
                if(!matchApk(target,device))continue;
                gotAbi |= !target.message(1).empty();gotDensity |= !target.message(4).empty();gotMulti |= !target.message(7).empty();
                if(!paths.add(path))throw bad("选出的 APK 路径重复");
                if(paths.size()>MAX_SELECTED)throw bad("选中的 APK 分包数量过多");
                matching++;
                Msg metadata=description.message(kind);
                if(kind==3){
                    metadata.only(1,2);String id=metadata.string(1,255);boolean master=metadata.bool(2);
                    if(!master&&id.isEmpty())throw bad("配置分包没有 split ID："+path);
                    if(!splitIds.add(id))throw bad("选中的 split ID 重复："+id);
                    if(master)masters++;
                    splitCount++;
                }else{
                    metadata.only(1,3);
                    if(metadata.has(3)&&!metadata.string(3,255).isEmpty())throw bad("独立功能 APK 暂不支持："+path);
                    for(Field f:metadata.list(1))standaloneFused.add(moduleName(f.string(200)));
                    standaloneCount++;
                }
            }
            if(selected){
                if(matching==0)throw bad("模块没有适合本机的 APK："+module.name);
                if(needAbi&&!gotAbi || needDensity&&!gotDensity || needMulti&&!gotMulti)
                    throw bad("模块缺少本机架构或屏幕密度所需的分包："+module.name);
                if(standaloneCount==0&&masters!=1)throw bad("模块必须包含且仅包含一个主分包："+module.name);
            }
        }
        if(standaloneCount>0){
            if(standaloneCount!=1||splitCount!=0||paths.size()!=1)throw bad("独立 APK 与其他分包发生混用，已阻止安装");
            if(!standaloneFused.isEmpty()&&!standaloneFused.containsAll(selectedModules))throw bad("独立 APK 缺少应合并的安装时模块");
        }else if(splitCount==0)throw bad("没有可安装的 APK");
        return Collections.unmodifiableSet(paths);
    }
    private static void include(String name,Map<String,ModuleInfo>modules,Set<String>fused,
                                Set<String>selected,Set<String>visiting)throws IOException{
        if(selected.contains(name)||fused.contains(name)&&!modules.containsKey(name))return;
        ModuleInfo module=modules.get(name);
        if(module==null)throw bad("缺少依赖模块："+name);
        if(!module.compatible)throw bad("依赖模块不符合本机条件："+name);
        if(!visiting.add(name))throw bad("模块依赖存在循环："+name);
        if(visiting.size()>256)throw bad("模块依赖过深");
        for(String dependency:module.dependencies)include(dependency,modules,fused,selected,visiting);
        visiting.remove(name);selected.add(name);
    }
    private static String moduleName(String name)throws IOException{
        if(name==null||!name.matches("[A-Za-z][A-Za-z0-9_]{0,199}"))throw bad("模块名称无效");return name;
    }
    private static String path(String value)throws IOException{
        if(value.isEmpty()||value.startsWith("/")||value.indexOf('\\')>=0||value.indexOf('\0')>=0||value.indexOf(':')>=0
                ||value.indexOf('\n')>=0||value.indexOf('\r')>=0||!value.toLowerCase(Locale.ROOT).endsWith(".apk"))throw bad("APK 路径无效");
        for(String part:value.split("/",-1))if(part.isEmpty()||part.equals(".")||part.equals(".."))throw bad("APK 路径包含越界或空目录");
        return value;
    }
    private static IOException bad(String reason){return new IOException("APKS："+reason);}

    private static final class Budget {
        final byte[] bytes;int fields;
        Budget(byte[] bytes){this.bytes=bytes;}
    }
    private static final class Field {
        final Budget budget;final int id,wire,start,end,depth;final long value;Msg parsed;
        Field(Budget b,int id,int wire,int start,int end,long value,int depth){budget=b;this.id=id;this.wire=wire;this.start=start;this.end=end;this.value=value;this.depth=depth;}
        Msg message()throws IOException{
            if(wire!=2)throw bad("元数据字段类型错误");
            if(parsed==null)parsed=new Msg(budget,start,end,depth+1);return parsed;
        }
        String string(int max)throws IOException{
            if(wire!=2||end-start>max*4)throw bad("元数据字符串类型或长度错误");
            try{
                String result=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(budget.bytes,start,end-start)).toString();
                if(result.length()>max||result.indexOf('\0')>=0)throw bad("元数据字符串过长或包含空字符");return result;
            }catch(CharacterCodingException e){throw bad("元数据不是有效 UTF-8");}
        }
    }
    private static final class Cursor {
        final byte[] bytes;final int end;int at;
        Cursor(byte[] b,int start,int end){bytes=b;at=start;this.end=end;}
        long varint()throws IOException{
            long result=0;
            for(int n=0;n<10;n++){
                if(at>=end)throw bad("protobuf 数值被截断");int value=bytes[at++]&255;
                if(n==9&&(value&254)!=0)throw bad("protobuf 数值溢出");
                result|=(long)(value&127)<<(7*n);
                if((value&128)==0)return result;
            }
            throw bad("protobuf 数值过长");
        }
        void skip(long count)throws IOException{if(count<0||count>end-at)throw bad("protobuf 长度越界");at+=(int)count;}
    }
    private static final class Msg {
        static final Msg EMPTY=new Msg();final List<Field>fields=new ArrayList<>();
        private Msg(){}
        Msg(Budget budget,int start,int end,int depth)throws IOException{
            if(depth>24)throw bad("protobuf 嵌套过深");Cursor cursor=new Cursor(budget.bytes,start,end);
            while(cursor.at<end){
                if(++budget.fields>MAX_FIELDS)throw bad("元数据字段过多");long key=cursor.varint();
                if(key<=0||key>0xffffffffL)throw bad("protobuf 字段编号无效");
                int id=(int)(key>>>3),wire=(int)(key&7);if(id==0)throw bad("protobuf 字段编号为零");
                int fieldStart=cursor.at,fieldEnd=fieldStart;long value=0;
                if(wire==0){value=cursor.varint();fieldEnd=cursor.at;}
                else if(wire==2){long size=cursor.varint();fieldStart=cursor.at;cursor.skip(size);fieldEnd=cursor.at;}
                else if(wire==1){cursor.skip(8);fieldEnd=cursor.at;}
                else if(wire==5){cursor.skip(4);fieldEnd=cursor.at;}
                else throw bad("不支持的 protobuf 字段类型");
                fields.add(new Field(budget,id,wire,fieldStart,fieldEnd,value,depth));
            }
        }
        boolean empty(){return fields.isEmpty();}
        boolean has(int id){for(Field f:fields)if(f.id==id)return true;return false;}
        List<Field>list(int id){List<Field>out=new ArrayList<>();for(Field f:fields)if(f.id==id)out.add(f);return out;}
        Field single(int id)throws IOException{Field out=null;for(Field f:fields)if(f.id==id){if(out!=null)throw bad("元数据单值字段重复");out=f;}return out;}
        Msg message(int id)throws IOException{Field field=single(id);return field==null?EMPTY:field.message();}
        String string(int id,int max)throws IOException{Field field=single(id);return field==null?"":field.string(max);}
        long number(int id,long max)throws IOException{
            Field field=single(id);if(field==null)return 0;
            if(field.wire!=0||field.value<0||field.value>max)throw bad("元数据整数无效或超出范围");return field.value;
        }
        boolean bool(int id)throws IOException{return number(id,1)!=0;}
        void only(int...allowed)throws IOException{
            for(Field field:fields){boolean known=false;for(int id:allowed)if(field.id==id){known=true;break;}
                if(!known)throw bad("出现当前版本不认识的元数据字段 "+field.id+"，为避免选错分包已停止");}
        }
    }
}
