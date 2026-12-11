Modify 扩展解压模块的第三方软件说明
================================

本目录随 APK 离线分发许可证和版权声明。Modify 使用公开的
libarchive-android 1.1.7 二进制依赖，不修改或重新签名待安装的第三方 APK。
以下版本及源码提交来自该版本的 Git 子模块和 CMakeLists.txt。

libarchive-android 1.1.7
  Maven: me.zhanghai.android.libarchive:library:1.1.7
  Commit: 7e26bae26b038eb074f64778feed40269cdc6c48
  Source: https://github.com/zhanghai/libarchive-android/tree/7e26bae26b038eb074f64778feed40269cdc6c48
  Copyright 2023 Google LLC
  License: Apache-2.0
  Text: libarchive-android-Apache-2.0.txt

libarchive 3.8.8
  Commit: 7219b0134d771dc4b51bf86b4d01761b87398b1b
  Source: https://github.com/libarchive/libarchive/tree/7219b0134d771dc4b51bf86b4d01761b87398b1b
  Licenses: BSD-2-Clause, component-specific BSD-3-Clause and public domain.
  The bundled BLAKE2 code is used under its Apache-2.0 option.
  Texts: libarchive-COPYING.txt, libarchive-file-NOTICES.txt,
         libarchive-android-Apache-2.0.txt
  The 159 source/header files selected in libarchive-android's CMake source
  list were reviewed. libarchive-file-NOTICES.txt preserves their available
  original notices; identical notices are grouped by corresponding file names.
  The small cpio format dispatch wrapper has no separate notice and is
  covered by the upstream COPYING statement.

bzip2/libbzip2 1.0.8
  Commit: 6a8690fc8d26c815e798c588f796eabe9d684cf0
  Source: https://sourceware.org/bzip2/
  Pinned mirror: https://github.com/libarchive/bzip2/tree/6a8690fc8d26c815e798c588f796eabe9d684cf0
  License: bzip2-1.0.6
  Text: bzip2-LICENSE.txt
  Original license blob: 81a37eab7a5be1a34456f38adb74928cc9073e9b

XZ Utils / liblzma
  Commit: d3e650e63c110e830fd5391e7f8b45df0b91d3da
  Source: https://github.com/tukaani-project/xz/tree/d3e650e63c110e830fd5391e7f8b45df0b91d3da
  Copyright (C) The XZ Utils authors and contributors
  License for the bundled liblzma library: BSD Zero Clause (0BSD).
  Texts: xz-COPYING.txt, xz-COPYING.0BSD.txt
  The command-line programs and scripts described in COPYING are not bundled.

LZ4 library and its xxHash implementation
  Commit: ebb370ca83af193212df4dcbadcc5d87bc0de2f0
  Source: https://github.com/lz4/lz4/tree/ebb370ca83af193212df4dcbadcc5d87bc0de2f0
  License: BSD-2-Clause
  Texts: lz4-LICENSE.txt, lz4-xxhash-LICENSE.txt

Zstandard / Zstd, including its xxHash implementation
  Commit: f8745da6ff1ad1e7bab384bd1f9d742439278e99
  Source: https://github.com/meta/zstd/tree/f8745da6ff1ad1e7bab384bd1f9d742439278e99
  The upstream repository moved from facebook/zstd to meta/zstd.
  Copyright (c) Meta Platforms, Inc. and affiliates. All rights reserved.
  xxHash: Copyright (c) Yann Collet - Meta Platforms, Inc
  Used under its BSD-3-Clause license option.
  Text: zstd-LICENSE.txt

Mbed TLS / mbedcrypto
  Commit: 068ff080b369adfac81509f9b57b2afabaf82dc5
  Source: https://github.com/Mbed-TLS/mbedtls/tree/068ff080b369adfac81509f9b57b2afabaf82dc5
  Used under its Apache-2.0 license option.
  Text: mbedtls-LICENSE.txt (upstream's complete dual-license document).

Android platform zlib
  libarchive-android links to Android's platform libz rather than shipping a
  separate zlib copy. The device's system software supplies that library.

Build provenance:
  https://github.com/zhanghai/libarchive-android/blob/7e26bae26b038eb074f64778feed40269cdc6c48/.gitmodules
  https://github.com/zhanghai/libarchive-android/blob/7e26bae26b038eb074f64778feed40269cdc6c48/library/CMakeLists.txt

This directory documents the added archive dependency and its bundled native
components. Original component license wording is retained in the named files.
