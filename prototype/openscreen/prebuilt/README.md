# Paperplane Cast probe native binaries

`libpaperplane_cast.so` embeds the Open Screen Cast V2 channel framer and
protobuf messages. The accompanying JNI bridge is in
`prototype/openscreen/wire.cc`. The Android probe provides discovery, TLS,
application status and playback in Kotlin. Its device identity is generated
on the TV. Sender compatibility must be tested on real devices.

The one-time build used a Linux x86-64 userspace, upstream gclient, GN and
Ninja, Open Screen revision `7e01e0d105ef3f972b9926b085326a525fc941f3`,
Chromium build revision `9eae7c82c57b9e64a85bcf3a246821dffd9d4d5e`
and Android NDK r27c. The GN shared library target compiled the bridge
against `//cast/common:channel` with Chromium's Android Clang toolchain,
the named JNI export configuration, Android liblog and the NDK unwinder.
The two release targets use Android API 26 and GN CPUs `arm` and `arm64`.

Run `kotlin prototype/openscreen/Build.main.kts` from the project root to
package the probe. It verifies each binary's SHA-256 and ELF architecture
before packaging it. License texts are included in the APK.
For a single-device APK, pass the ABI as the final script argument,
such as `kotlin prototype/openscreen/Build.main.kts armeabi-v7a`.
