# AirPlay native inputs

This feature owns five native AirPlay libraries per ABI in `jniLibs`. Kotlin Toolchain 0.14.1 reads native inputs from the Android application's packaging layout, so `app/jniLibs` is a relative symlink to this directory. Remove the link after the packaging tool can consume a feature-owned JNI directory directly and an APK comparison confirms all 15 native inputs. Run `shasum -a 256 -c ../SHA256SUMS` from `feature/airplay/jniLibs` to verify the inputs.

`libairplay_native.so`, `libc++_shared.so`, `libcrypto.so` and `liboboe.so` are from the upstream v0.0.36 APK. The pinned source revision, upstream APK checksum, NDK version and license are in the app's bundled notices.

`libairplay_receiver.so` contains the patched JNI bridge, Android RAOP callbacks, audio engine, and the UxPlay `raop.c`, `airplay_video.c`, `raop_rtp.c` and `raop_buffer.c` translation units. Only JNI methods are exported. The locally bound RAOP callbacks create, decode with, and destroy the same shim-owned engine. The audio RTP producer and Android callback consumer both use the shim’s private build of `audio_decode_struct`, with a confirmed-empty count in the original trailing padding. The application uses the same JNI entry points on all three ABIs. `kotlin build` consumes the prepared libraries directly.

The receiver forwards an optional `clientBundleID` from a verified audio setup or its linked video request. Sender device labels come from separate fields. If the request omits the application identifier, Kotlin treats the source application as unknown.

The receiver routes playback through a shim callback to keep the full media URL out of its normal logs. The pinned legacy library still contains its original diagnostic strings.

## Mirror audio

The mirror SETUP callback runs before UxPlay starts its audio RTP thread. It stops the previous output callback if active, joins the old decoder's MediaCodec drain, discards stale buffered PCM, and resets timeline priming. The producer reanchors its PTS clock on the first timestamped write. The first start preserves PCM received since SETUP. The markers `Mirror audio SETUP entered` and `Mirror audio first packet` bracket native setup and arrival of the first nonempty encoded packet. Device playout occurs later.

`nativeServerAudioStandby` synchronously pauses and flushes the device queue. It returns true only for a flushed mirror stream. A backend error closes the stream so the next start can open a new one. A hard stop closes retained output as well. A delayed error callback can reopen only the stream and callbacks it belongs to.

When the caller selects software AAC, the engine first tries the pinned FFmpeg decoder and falls back to MediaCodec on initialization failure. Software ALAC retains its existing selection policy. Each FFmpeg input access unit uses an owned, zero-padded AVPacket. PCM is written using the sample count and rate of each decoded frame. The pinned AAC decoder supports the receiver's plain AAC-ELD stereo configuration with frame lengths of 480 and 512.

The little-endian audio debug snapshot includes three unsigned 32-bit mirror counters after the original 38 bytes. Byte 38 counts nonempty packets delivered to the decoder after the UxPlay reorder/resend buffer. Byte 42 counts unfilled forward sequence gaps. Byte 46 counts continuity resets. SETUP clears the counters, FLUSH clears the sequence anchor, and a large ambiguous jump starts a new sequence run. These counters describe the delivery boundary. Measuring packet loss on a specific network link requires independent evidence.

The mirror startup probe adds three signed 32-bit millisecond offsets from that mirror SETUP on CLOCK_MONOTONIC. Byte 50 is the first nonempty encoded access unit entering the engine, byte 54 the first decoded PCM block containing a nonzero int16 sample, and byte 58 the first Oboe callback whose post-gain output contains a nonzero sample. An unknown phase reads as −1. Zero-filled priming and underruns leave the output marker pending. Each SETUP starts a new observation and each PCM probe stops scanning after its first hit. The callback measurement refers to the filled block. Speaker routing, hardware gain, physical playout time and acoustic A/V alignment require separate evidence.

For mirrored AAC-ELD (`usingScreen` and compression type 8), an explicit header-only or four-byte no-data marker occupies its own sequence slot once the reorder queue has a known position. Contiguous confirmed slots advance without producing PCM or requesting resends. Missing slots still use UxPlay's recovery window. A real payload can replace a queued placeholder for its sequence. One `Mirror audio resumed after confirmed no-data slots` info message per SETUP records the first resumed payload that follows such slots. The post-reorder missing counter excludes those confirmed slots.

## Rebuild

The receiver reports the sender identity after successful PIN setup or signed pair verification. The local device list stores a digest of the sender's public key and the display metadata. With PIN enabled, forgetting a sender requires fresh PIN pairing before the old registration can resume. A pending PIN or a discovery request creates no history entry.

Use the [pinned `android-airplay-server` fork revision](https://github.com/altered-dev/android-airplay-server/tree/0035245627a5a9c100553e5e4a39a62988f8dccb). This revision includes the modified JNI sources, headers, and UxPlay tree. The script also needs Android NDK `27.2.12479018`, host C and C++17 compilers, host OpenSSL development headers and libcrypto (set `HOST_OPENSSL_ROOT` for a nonstandard installation), and an absolute path to a new staging directory outside any Git worktree. The source checkout stays read-only.

```sh
git clone --branch paperplane-receiver https://github.com/altered-dev/android-airplay-server.git "$receiver_source"
git -C "$receiver_source" checkout --detach 0035245627a5a9c100553e5e4a39a62988f8dccb
git -C "$receiver_source" submodule update --init -- app/src/main/cpp/third_party/libplist
bash feature/airplay/native/build-receiver.sh prepare "$stage" "$receiver_source" "$ndk" "$oboe_aar" "$ffmpeg_tar"
bash feature/airplay/native/build-receiver.sh build "$stage" "$receiver_source" "$ndk"
```

Use Google's [Oboe 1.9.3 AAR](https://dl.google.com/dl/android/maven2/com/google/oboe/oboe/1.9.3/oboe-1.9.3.aar) and the [pinned FFmpeg source archive](https://codeload.github.com/FFmpeg/FFmpeg/tar.gz/38b88335f99e76ed89ff3c93f877fdefce736c13). The script checks both SHA-256 digests, obtains the Oboe public headers and configures the pinned FFmpeg public headers for each ABI. Decoder implementations are linked from the existing `libairplay_native.so`.

The build runs host regressions for PCM onset, ±300 ms timestamp discontinuities, post-reorder sequence accounting and the actual UxPlay audio reorder queue, then produces `$stage/output/<abi>/libairplay_receiver.so` for all three API 26 targets with 16 KiB ELF load alignment. Install these three files under `feature/airplay/jniLibs/<abi>/`, update the shim digests, then verify all 15 packaged inputs with the command above.
