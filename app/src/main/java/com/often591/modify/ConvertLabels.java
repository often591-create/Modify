package com.often591.modify;

import android.content.Context;

/** Display-only localisation of the plain-Java converter labels (kept Chinese in the host-tested classes). */
final class ConvertLabels {
    private static final String[] TOKENS = {"（ZIP 容器）", "未识别的文件", "其他文件", "空文件", "纯文本", "压缩包", "表格",
            "文档", "数据", "音频", "视频", "图片", "文件", "／", "（", "）"};
    private ConvertLabels() { }

    static String mode(Context context, ConvertPolicy.Mode mode) {
        int id = context.getResources().getIdentifier("cvm_" + mode.name().toLowerCase(java.util.Locale.ROOT), "string", context.getPackageName());
        return id == 0 ? mode.label : context.getString(id);
    }

    /** Replaces the fixed Chinese words of a detector label with the current language. */
    static String detected(Context context, String label) {
        if (label == null) return "";
        String out = label;
        for (int i = 0; i < TOKENS.length; i++) {
            if (!out.contains(TOKENS[i])) continue;
            int id = context.getResources().getIdentifier("cvt_" + i, "string", context.getPackageName());
            if (id != 0) out = out.replace(TOKENS[i], context.getString(id));
        }
        return out;
    }
}
