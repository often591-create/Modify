package com.often591.modify;

import android.content.Context;

/** Display-only localisation of the plain-Java converter labels (kept Chinese in the host-tested classes). */
final class ConvertLabels {
    private static final String[] TOKENS = {"（ZIP 容器）", "未识别的文件", "其他文件", "空文件", "纯文本", "压缩包", "表格",
            "文档", "数据", "音频", "视频", "图片", "文件", "／", "（", "）"};
    private ConvertLabels() { }

    private static final int[] WORDS={
        R.string.cvt_0,R.string.cvt_1,R.string.cvt_2,R.string.cvt_3,
        R.string.cvt_4,R.string.cvt_5,R.string.cvt_6,R.string.cvt_7,
        R.string.cvt_8,R.string.cvt_9,R.string.cvt_10,R.string.cvt_11,
        R.string.cvt_12,R.string.cvt_13,R.string.cvt_14,R.string.cvt_15
    };

    static String category(Context context,String category) {
        switch (category) {
            case "图片": return context.getString(R.string.desk_cat_images);
            case "文档": return context.getString(R.string.desk_cat_documents);
            case "音频": return context.getString(R.string.desk_cat_audio);
            case "视频": return context.getString(R.string.desk_cat_video);
            case "文本／数据": return context.getString(R.string.desk_cat_data);
            case "压缩／打包": return context.getString(R.string.desk_cat_archives);
            default: return category;
        }
    }

    static String mode(Context context, ConvertPolicy.Mode mode) {
        switch(mode) {
            case JPEG: return context.getString(R.string.cvm_jpeg);
            case PNG: return context.getString(R.string.cvm_png);
            case WEBP: return context.getString(R.string.cvm_webp);
            case IMAGE_PDF: return context.getString(R.string.cvm_image_pdf);
            case PDF_PNG: return context.getString(R.string.cvm_pdf_png);
            case PDF_JPEG: return context.getString(R.string.cvm_pdf_jpeg);
            case AUDIO_WAV: return context.getString(R.string.cvm_audio_wav);
            case AUDIO_M4A: return context.getString(R.string.cvm_audio_m4a);
            case VIDEO_MP4: return context.getString(R.string.cvm_video_mp4);
            case CSV_JSON: return context.getString(R.string.cvm_csv_json);
            case CSV_HTML: return context.getString(R.string.cvm_csv_html);
            case JSON_CSV: return context.getString(R.string.cvm_json_csv);
            case TEXT_HTML: return context.getString(R.string.cvm_text_html);
            case TEXT_UTF8: return context.getString(R.string.cvm_text_utf8);
            case TEXT_UTF16: return context.getString(R.string.cvm_text_utf16);
            case FILE_ZIP: return context.getString(R.string.cvm_file_zip);
            case FILE_GZIP: return context.getString(R.string.cvm_file_gzip);
            case ARCHIVE_ZIP: return context.getString(R.string.cvm_archive_zip);
            case BMP: return context.getString(R.string.cvm_bmp);
            case ICO: return context.getString(R.string.cvm_ico);
            case ARCHIVE_EXTRACT: return context.getString(R.string.cvm_archive_extract);
            case AAC_96: return context.getString(R.string.cvm_aac_96);
            case AAC_128: return context.getString(R.string.cvm_aac_128);
            case AAC_192: return context.getString(R.string.cvm_aac_192);
            case AAC_256: return context.getString(R.string.cvm_aac_256);
            case DOCX_TEXT: return context.getString(R.string.cvm_docx_text);
            case PPTX_TEXT: return context.getString(R.string.cvm_pptx_text);
            case XLSX_CSV: return context.getString(R.string.cvm_xlsx_csv);
            case TXT_PDF: return context.getString(R.string.cvm_txt_pdf);
            case DOCX_PDF: return context.getString(R.string.cvm_docx_pdf);
            case PPTX_PDF: return context.getString(R.string.cvm_pptx_pdf);
            case CSV_PDF: return context.getString(R.string.cvm_csv_pdf);
            case XLSX_PDF: return context.getString(R.string.cvm_xlsx_pdf);
            case TXT_DOCX: return context.getString(R.string.cvm_txt_docx);
            case CSV_XLSX: return context.getString(R.string.cvm_csv_xlsx);
            case XLSX_JSON: return context.getString(R.string.cvm_xlsx_json);
            case XLSX_HTML: return context.getString(R.string.cvm_xlsx_html);
            case JSONOBJ_CSV: return context.getString(R.string.cvm_jsonobj_csv);
            case JSONOBJ_XLSX: return context.getString(R.string.cvm_jsonobj_xlsx);
            case PDF_TEXT: return context.getString(R.string.cvm_pdf_text);
            case PDF_MERGE: return context.getString(R.string.cvm_pdf_merge);
            case PDF_SPLIT: return context.getString(R.string.cvm_pdf_split);
            case AUDIO_FLAC: return context.getString(R.string.cvm_audio_flac);
            case VIDEO_GIF: return context.getString(R.string.cvm_video_gif);
            case VIDEO_FRAMES: return context.getString(R.string.cvm_video_frames);
            case VIDEO_720: return context.getString(R.string.cvm_video_720);
            case VIDEO_480: return context.getString(R.string.cvm_video_480);
            default: return mode.label;
        }
    }

    /** Replaces the fixed Chinese words of a detector label with the current language. */
    static String detected(Context context, String label) {
        if (label == null) return "";
        String out = label;
        for (int i = 0; i < TOKENS.length; i++) {
            if (!out.contains(TOKENS[i])) continue;
            out = out.replace(TOKENS[i], context.getString(WORDS[i]));
        }
        return out;
    }

    /** Localises plain-Java engine progress step strings to the active UI language. */
    static String step(Context context, String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.startsWith("读取文件 ")) return context.getString(R.string.cvs_reading, raw.substring(5));
        if (raw.startsWith("排版 PDF ")) return context.getString(R.string.cvs_pdf_layout, raw.substring(7));
        if (raw.startsWith("正在转换 PDF 第 ") && raw.endsWith(" 页"))
            return context.getString(R.string.cvs_pdf_page, raw.substring(11, raw.length() - 2));
        if (raw.startsWith("压缩 ")) return context.getString(R.string.cvs_compressing, raw.substring(3));
        if (raw.startsWith("重新压缩 ")) return context.getString(R.string.cvs_repacking, raw.substring(5));
        if (raw.startsWith("解压 ")) return context.getString(R.string.cvs_extracting, raw.substring(3));
        if (raw.startsWith("解压完成，共 ") && raw.endsWith(" 项"))
            return context.getString(R.string.cvs_extracted, raw.substring(7, raw.length() - 2));
        switch (raw) {
            case "保存转换结果": return context.getString(R.string.cvs_saving);
            case "读取并核对已保存文件": return context.getString(R.string.cvs_verifying);
            case "转换、保存及回读验证完成": return context.getString(R.string.cvs_verified);
            case "正在转换图片": return context.getString(R.string.cvs_image);
            case "图片转换完成": return context.getString(R.string.cvs_image_done);
            case "正在生成兼容 PDF": return context.getString(R.string.cvs_pdf_compat);
            case "转换完成": return context.getString(R.string.cvs_done);
            case "读取压缩包": return context.getString(R.string.cvs_archive_read);
            case "重新封装媒体轨道": return context.getString(R.string.cvs_remux);
            case "压缩视频": return context.getString(R.string.cvs_video_compress);
            case "导出画面": return context.getString(R.string.cvs_video_frames);
            case "解码音频…": return context.getString(R.string.cvs_audio_decode);
            case "编码为 AAC": return context.getString(R.string.cvs_aac_encode);
            case "读取 PCM 音频": return context.getString(R.string.cvs_pcm_read);
            case "解码音频为 PCM WAV": return context.getString(R.string.cvs_wav_decode);
            case "媒体转换完成": return context.getString(R.string.cvs_media_done);
            default: return raw;
        }
    }
}
