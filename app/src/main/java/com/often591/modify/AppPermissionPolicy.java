package com.often591.modify;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads only an exact package's primary-user runtime-permission section. */
final class AppPermissionPolicy {
    static final class State {
        final boolean granted;
        final String flags;
        State(boolean granted, String flags) { this.granted = granted; this.flags = flags; }
        private Set<String> flagSet() {
            Set<String> set=new HashSet<>();
            for(String flag:flags.split("[|, ]+"))if(!flag.isEmpty())set.add(flag);
            return set;
        }
        boolean sameFlags(State other){return other!=null&&flagSet().equals(other.flagSet());}
        boolean same(State other){return other!=null&&granted==other.granted&&sameFlags(other);}
        String blockedReason() {
            if (flags.contains("SYSTEM_FIXED") || flags.contains("POLICY_FIXED"))
                return "此权限被系统或设备策略固定，不能修改";
            if (flags.contains("GRANTED_BY_ROLE") || flags.contains("GRANTED_BY_DEFAULT"))
                return "此权限由系统默认或角色授予，请使用系统设置调整";
            // These grants have lifecycle semantics that a simple grant/revoke cannot restore.
            if (flags.contains("ONE_TIME") || flags.contains("AUTO_REVOKED")
                    || flags.contains("REVOKE_WHEN_REQUESTED") || flags.contains("REVIEW_REQUIRED"))
                return "此权限含一次性或自动撤销状态，请在系统权限页面调整，以免丢失原有策略";
            Set<String> allowed = new HashSet<>(Arrays.asList("USER_SET", "USER_FIXED",
                    "GRANTED_BY_DEFAULT", "GRANTED_BY_ROLE", "USER_SENSITIVE_WHEN_GRANTED",
                    "USER_SENSITIVE_WHEN_DENIED", "RESTRICTION_INSTALLER_EXEMPT",
                    "RESTRICTION_SYSTEM_EXEMPT", "RESTRICTION_UPGRADE_EXEMPT"));
            for (String part : flags.split("[|, ]+"))
                if (!part.isEmpty() && !allowed.contains(part))
                    return "系统返回了无法安全还原的权限标记：" + part;
            return null;
        }
    }
    private static int indent(String s) {
        int count = 0;
        while (count < s.length() && Character.isWhitespace(s.charAt(count))) count++;
        return count;
    }
    static State parse(String dump, String pkg, String permission) {
        if (!BoundedCommandOutput.isComplete(dump) || !AppCommandPolicy.validPermission(permission))
            throw new IllegalArgumentException("系统权限信息不完整，已阻止修改");
        boolean inPackage = false, inUser = false, inRuntime = false, foundPackage = false;
        boolean foundUser = false, foundRuntime = false;
        int packageIndent = -1, userIndent = -1, runtimeIndent = -1;
        State found = null;
        Pattern user = Pattern.compile("^User (\\d+):.*$");
        Pattern state = Pattern.compile("^" + Pattern.quote(permission)
                + "[:,]\\s*granted=(true|false),\\s*flags=\\[([^]]*)]\\s*$");
        for (String line : dump.split("\\r\\n|\\r|\\n")) {
            String trim = line.trim();
            String lower = trim.toLowerCase(Locale.ROOT);
            if (lower.startsWith("error:") || lower.startsWith("failure") || lower.startsWith("failed:")
                    || lower.startsWith("exception") || lower.startsWith("permission denial")
                    || lower.startsWith("java.lang.securityexception") || lower.startsWith("securityexception"))
                throw new IllegalArgumentException("系统权限信息包含错误，已阻止修改");
            int depth = indent(line);
            if (trim.startsWith("Package [")) {
                inPackage = trim.startsWith("Package [" + pkg + "] (");
                inUser = false; inRuntime = false;
                if (inPackage) {
                    if (foundPackage) throw new IllegalArgumentException("系统返回多个应用权限区段，已阻止修改");
                    foundPackage = true; packageIndent = depth;
                }
                continue;
            }
            if (!inPackage || trim.isEmpty()) continue;
            if (depth <= packageIndent) { inPackage = false; inUser = false; inRuntime = false; continue; }
            Matcher u = user.matcher(trim);
            if (u.matches()) {
                inUser = "0".equals(u.group(1)); inRuntime = false; userIndent = depth;
                if (inUser) {
                    if (foundUser) throw new IllegalArgumentException("系统返回多个主用户权限区段，已阻止修改");
                    foundUser = true;
                }
                continue;
            }
            if (!inUser) continue;
            if (depth <= userIndent) { inUser = false; inRuntime = false; continue; }
            if (trim.equals("runtime permissions:")) {
                if (foundRuntime) throw new IllegalArgumentException("系统返回多个运行时权限区段，已阻止修改");
                foundRuntime = true; inRuntime = true; runtimeIndent = depth; continue;
            }
            if (!inRuntime) continue;
            if (depth <= runtimeIndent) { inRuntime = false; continue; }
            // Count even malformed declarations of the exact permission; a valid first row
            // must never mask a conflicting or unknown second row.
            if (!trim.startsWith(permission)) continue;
            if (trim.length() > permission.length()) {
                char next = trim.charAt(permission.length());
                if (Character.isLetterOrDigit(next) || next == '_' || next == '.') continue;
            }
            Matcher m = state.matcher(trim);
            if (!m.matches()) throw new IllegalArgumentException("系统返回无法识别的权限记录，已阻止修改");
            if (found != null) throw new IllegalArgumentException("权限记录存在多个结果，已阻止修改");
            found = new State(Boolean.parseBoolean(m.group(1)), m.group(2).trim());
        }
        if (!foundPackage || found == null)
            throw new IllegalArgumentException("系统未提供可核实的主用户权限状态，请在系统权限页面调整");
        return found;
    }
}

