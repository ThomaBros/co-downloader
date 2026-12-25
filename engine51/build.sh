#!/bin/bash
# Engine parts for Android 5 (32-bit phones, and x86_64 for the PC test phone). Same names and zip layout as youtubedl-android 0.18.1.
set -e
cd /j/145-AI-jobs/-android-WORKSHOP-/CO-Downloader/engine51
D=../../_tools/downloads/xcover3-engine; B=$D/ndk/x/android-ndk-r27d/toolchains/llvm/prebuilt/windows-x86_64/bin; Q=$(ls -d $D/quickjs/new/x/*/)
one(){ # abi, target
  O=out/$1; mkdir -p $O
  $B/clang --target=$2 -O2 -fPIE -pie py.c -L$D/py-$1/x/jniLibs/$1 -lpython3.11 -Wl,--hash-style=both -s -o $O/libpython.so
  $B/clang --target=$2 -O2 -fPIE -pie -w -D_GNU_SOURCE -DQUICKJS_NG_BUILD -DQJS_BUILD_LIBC -DNDEBUG -I$Q $Q/{qjs,quickjs,quickjs-libc,dtoa,libregexp,libunicode}.c $Q/gen/{repl,standalone}.c -lm -ldl -Wl,--hash-style=both -lm -s -o $O/libqjs.so
  cp $D/ff15/jni/$1/{libffmpeg.so,libffprobe.so,libffmpeg.zip.so} $O/
  python pack.py $D $1 $O/libpython.zip.so
  python quiet.py $O/*.so
}
one armeabi-v7a armv7a-linux-androideabi21
one x86_64 x86_64-linux-android21
ls -la out/*
