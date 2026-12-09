#!/bin/bash
# Usage in feature/airplay/README.md. The fork checkout is read-only.
set -euo pipefail
phase=$1
stage=$2
source=$3
ndk=$4
airplay=$(cd "$(dirname "$0")/.." && pwd)
root=$(cd "$airplay/../.." && pwd)
cpp="$source/app/src/main/cpp"
ux="$stage/UxPlay"
native="$stage/cpp"
ff="$stage/ffmpeg"
bin=$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin)
pin=0035245627a5a9c100553e5e4a39a62988f8dccb
ffpin=38b88335f99e76ed89ff3c93f877fdefce736c13
test "$(git -C "$source" rev-parse HEAD)" = "$pin"
grep -Fx 'Pkg.Revision = 27.2.12479018' "$ndk/source.properties"
test -x "$bin/clang"

if [[ $phase == prepare ]]; then
    # Refuse to overwrite partial or previously consumed staging trees.
    mkdir "$stage" "$native" "$ff"
    oboe=$5
    archive=$6
    echo "5125d71f037e187c61d1b214eff9422723496d78136552fe90198f9077e0ae3b  $oboe" | shasum -a 256 -c -
    echo "2ae7e42343cfffb811d15cfe98b6d005f082595fcdf034d30a4ff90cfed9f9c6  $archive" | shasum -a 256 -c -
    test "$(git -C "$cpp/third_party/libplist" rev-parse HEAD)" = f41b1ea67045e0c09339974d83e389972d84f166
    test "$(git -C "$source" rev-parse "$pin:app/src/main/cpp/third_party/ffmpeg")" = "$ffpin"
    git -C "$source" archive "$pin:app/src/main/cpp" | tar xf - -C "$native"
    git -C "$cpp/third_party/libplist" archive HEAD include | tar xf - -C "$native/third_party/libplist"
    mv "$native/third_party/UxPlay" "$ux"
    unzip -qo "$oboe" 'prefab/modules/oboe/include/*' -d "$stage"
    tar xzf "$archive" --strip-components=1 -C "$ff"
elif [[ $phase == build ]]; then
    test "$(cat "$stage/source-revision")" = "$pin"
    "${HOST_CXX:-c++}" -std=c++17 -I"$native" -I"$native/paperplane" "$airplay/native/test-timeline.cpp" -o "$stage/test-timeline"
    "$stage/test-timeline"
    "${HOST_CXX:-c++}" -std=c++17 -I"$native/paperplane" "$airplay/native/test-rtp-sequence.cpp" -o "$stage/test-rtp-sequence"
    "$stage/test-rtp-sequence"
    host_crypto=()
    if [[ -n "${HOST_OPENSSL_ROOT:-}" ]]; then
        host_crypto=(-I"$HOST_OPENSSL_ROOT/include" -L"$HOST_OPENSSL_ROOT/lib")
    elif command -v brew >/dev/null; then
        openssl=$(brew --prefix openssl@3)
        host_crypto=(-I"$openssl/include" -L"$openssl/lib")
    fi
    case $(uname -s) in
        Darwin) dead_code=-Wl,-dead_strip ;;
        *) dead_code=-Wl,--gc-sections ;;
    esac
    "${HOST_CC:-cc}" -O2 -ffunction-sections "$dead_code" ${host_crypto[@]+"${host_crypto[@]}"} \
        -I"$ux/lib" -I"$native/third_party/libplist/include" "$airplay/native/test-raop-markers.c" \
        "$ux"/lib/{raop_buffer,byteutils,logger,crypto}.c -lcrypto -o "$stage/test-raop-markers"
    "$stage/test-raop-markers"
else
    echo 'Expected prepare or build' >&2
    exit 2
fi

for target in armv7a-linux-androideabi:armeabi-v7a:arm aarch64-linux-android:arm64-v8a:aarch64 x86_64-linux-android:x86_64:x86_64; do
    IFS=: read -r triple abi arch <<< "$target"
    output="$stage/output/$abi"
    cfg="$stage/config/$abi"
    cc="$bin/${triple}26-clang"
    cxx="$cc++"
    if [[ $phase == prepare ]]; then
        mkdir -p "$cfg"
        cpu=()
        if [[ $arch == arm ]]; then cpu=(--cpu=armv7-a); fi
        (cd "$cfg" && "$ff/configure" --target-os=android --arch="$arch" ${cpu[@]+"${cpu[@]}"} --enable-cross-compile \
            --cc="$cc" --cxx="$cxx" --ar="$bin/llvm-ar" --nm="$bin/llvm-nm" --ranlib="$bin/llvm-ranlib" \
            --strip="$bin/llvm-strip" --sysroot="$bin/../sysroot" --enable-pic --disable-asm --disable-x86asm \
            --disable-all --disable-debug --disable-network --disable-autodetect --enable-avcodec \
            --enable-decoder=alac,aac --enable-static --disable-shared)
        continue
    fi

    mkdir -p "$output"
    flags=(-O2 -fPIC -DNDEBUG -DANDROID "-ffile-prefix-map=$stage=receiver" "-ffile-prefix-map=$root=paperplane"
        -I"$native/paperplane" -I"$native" -I"$ux/lib" -I"$ux/lib/llhttp" -I"$ux/lib/playfair"
        -I"$native/third_party/libplist/include")
    for unit in "$ux/lib/raop.c" "$ux/lib/raop_rtp.c" "$ux/lib/raop_buffer.c" "$ux/lib/airplay_video.c" "$native/android_raop_callbacks.c"; do
        "$cc" "${flags[@]}" -DPLIST_210 -DTARGET_RT_LITTLE_ENDIAN=1 -c "$unit" -o "$output/$(basename "$unit").o"
    done
    for unit in native_bridge audio_engine; do
        "$cxx" "${flags[@]}" -std=c++17 -I"$stage/prefab/modules/oboe/include" -I"$cfg" -I"$ff" \
            -c "$native/$unit.cpp" -o "$output/$unit.o"
    done
    "$cxx" -shared -nostdlib++ -Wl,-Bsymbolic-functions -Wl,-z,defs -Wl,-z,max-page-size=16384 \
        -Wl,--build-id=sha1 -Wl,-soname,libairplay_receiver.so "-Wl,--version-script=$airplay/native/receiver.map" \
        -L"$airplay/jniLibs/$abi" "$output"/*.o -lairplay_native -lcrypto -loboe -lmediandk -llog -landroid \
        -lc++_shared -o "$output/libairplay_receiver.so"
    shasum -a 256 "$output/libairplay_receiver.so"
done

if [[ $phase == prepare ]]; then
    printf '%s\n' "$pin" > "$stage/source-revision"
fi
