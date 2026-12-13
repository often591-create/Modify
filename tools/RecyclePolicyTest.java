package com.often591.modify;

/** Recycle-bin path rules and the journal shapes that may replay a move into or out of the bin. */
public final class RecyclePolicyTest {
    static int checks;
    static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }

    public static void main(String[] args) {
        String pkg = FilePolicy.DATA + "/com.example.app", id = "20261212-083015-0a1b2c";
        String source = pkg + "/files/sub/note.txt", item = pkg + "/" + FilePolicy.RECYCLE + "/" + id + "/note.txt";
        check(FilePolicy.packageDir(source).equals(pkg), "package dir");
        check(FilePolicy.recyclable(source), "file below a package directory can be recycled");
        check(!FilePolicy.recyclable(pkg), "the package directory itself holds the bin and cannot enter it");
        check(!FilePolicy.recyclable(FilePolicy.DATA), "root");
        check(FilePolicy.recycleTarget(source, id).equals(item), "target slot " + FilePolicy.recycleTarget(source, id));
        check(FilePolicy.recycleTarget(source, "2026-bad") == null, "bad id");
        check(FilePolicy.recycleTarget(item, id) == null, "nothing inside the bin is recycled again");
        check(FilePolicy.recycleItem(item) && !FilePolicy.recycleSlot(item), "item shape");
        check(FilePolicy.recycleSlot(FilePolicy.parent(item)) && !FilePolicy.recycleItem(FilePolicy.parent(item)), "slot shape");
        check(FilePolicy.inRecycle(pkg + "/" + FilePolicy.RECYCLE) && FilePolicy.inRecycle(item) && !FilePolicy.inRecycle(source), "inRecycle");
        check(!FilePolicy.inRecycle(pkg + "/files/" + FilePolicy.RECYCLE), "only the package-level bin is special");
        check(FilePolicy.recycleIdOf(item).equals(id), "id of item");
        check(FilePolicy.validRecycle(source, item), "move into own package bin");
        check(!FilePolicy.validRecycle(FilePolicy.DATA + "/com.other/files/note.txt", item), "never across packages");
        check(!FilePolicy.validRecycle(FilePolicy.OBB + "/com.example.app/main.obb", item), "never across data/obb roots");
        check(FilePolicy.validRestore(item, source), "restore to original");
        check(FilePolicy.validRestore(item, pkg + "/note (2).txt"), "restore under another name in the same package");
        check(!FilePolicy.validRestore(item, FilePolicy.DATA + "/com.other/note.txt"), "restore across packages");
        check(!FilePolicy.validRestore(item, pkg), "restore onto the package directory");
        check(!FilePolicy.validRestore(item, pkg + "/" + FilePolicy.RECYCLE + "/" + id + "/other.txt"), "restore into the bin");
        check(!FilePolicy.validRestore(source, pkg + "/x.txt"), "only bin items restore");
        check(FilePolicy.validFileUndo("rename", pkg + "/files/a", pkg + "/files/b"), "rename undo kept");
        check(!FilePolicy.validFileUndo("delete", item, source), "delete is never an undo");

        String[] restore = {"modify-file", "restore", item, source};
        check(UndoPolicy.normalize("@file:" + source, restore) != null, "journal accepts restore inverse");
        check(UndoPolicy.normalize("@file:" + item, restore) == null, "scope must be the original path");
        String[] back = {"modify-file", "recycle", pkg + "/note (2).txt", item};
        check(UndoPolicy.normalize("@file:" + item, back) != null, "journal accepts move-back inverse of a restore");
        check(UndoPolicy.normalize("@file:" + item, new String[]{"modify-file", "recycle", FilePolicy.DATA + "/com.other/x", item}) == null,
                "move-back across packages rejected");
        check(UndoPolicy.normalize("@file:" + source, new String[]{"modify-file", "purge", FilePolicy.parent(item), source}) == null,
                "purge is never replayed from the journal");
        check(UndoPolicy.normalize("@file:" + source, new String[]{"modify-file", "restore", item, source + "\n"}) == null, "control chars");
        // The native opener reports a missing directory as "... (errno 2)"; the restore fallback relies on it.
        check(FilePolicy.notFoundMessage("文件或目录已不存在，请刷新 (errno 2)"), "native ENOENT detected");
        check(!FilePolicy.notFoundMessage("路径不是目录，已停止访问 (errno 20)"), "ENOTDIR is not missing");
        check(!FilePolicy.notFoundMessage("系统拒绝访问 (errno 13)"), "EACCES is not missing");
        check(!FilePolicy.notFoundMessage("(errno 21)"), "errno 21 is not errno 2");
        check(!FilePolicy.notFoundMessage(null), "null message");
        System.out.println("RecyclePolicyTest: " + checks + " checks passed");
    }
}
