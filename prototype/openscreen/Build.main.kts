import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.CRC32

val root = File(".").canonicalFile
val src = root.resolve("prototype/openscreen")
val supportedAbis = listOf("armeabi-v7a", "arm64-v8a")
require(args.size <= 1 && args.all { it in supportedAbis }) { "Expected optional ABI: ${supportedAbis.joinToString()}" }
val abis = args.singleOrNull()?.let { listOf(it) } ?: supportedAbis
val out = root.resolve("out/cast-probe").resolve(args.singleOrNull() ?: "").apply { mkdirs() }
val sdk = File(System.getenv("ANDROID_HOME") ?: "${System.getProperty("user.home")}/Library/Android/sdk")
val tools = sdk.resolve("build-tools/36.0.0")
val platform = sdk.resolve("platforms/android-36/android.jar")
val kotlin = File(System.getProperty("kotlin.home"))
fun run(vararg args: String) {
    val p = ProcessBuilder(args.toList()).inheritIO()
    p.environment().remove("KOTLIN_RUNNER")
    check(p.start().waitFor() == 0) { "Command failed: ${args.first()}" }
}
val prebuilts = src.resolve("prebuilt")
val hashes = prebuilts.resolve("SHA256SUMS").readLines().associate { line ->
    val fields = line.trim().split(Regex("\\s+"), limit = 2)
    require(fields.size == 2 && fields[0].matches(Regex("[a-f0-9]{64}")))
    fields[1] to fields[0]
}
val libraries = abis.associateWith {
    val path = "$it/libpaperplane_cast.so"
    prebuilts.resolve(path).also { lib ->
        val bytes = lib.readBytes()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { byte -> "%02x".format(byte) }
        check(hash == hashes[path]) { "Wrong SHA-256 for $path" }
        val isArm32 = it == "armeabi-v7a"
        check(bytes.size >= 64 && bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(127, 69, 76, 70)) &&
            bytes[4].toInt() == (if (isArm32) 1 else 2) && bytes[5].toInt() == 1 &&
            bytes[16].toInt() == 3 && bytes[17].toInt() == 0 &&
            (bytes[18].toInt() and 255) == (if (isArm32) 40 else 183) && bytes[19].toInt() == 0) {
            "Invalid ELF class, type or architecture for $path"
        }
    }
}
val jar = out.resolve("probe.jar")
run(kotlin.resolve("bin/kotlinc").path, "-jvm-target", "1.8", "-classpath", platform.path, "-d", jar.path,
    *src.listFiles()!!.filter { it.extension == "kt" }.map { it.path }.toTypedArray())
val dex = out.resolve("probe.dex.zip")
run(tools.resolve("d8").path, "--min-api", "26", "--lib", platform.path, "--output", dex.path, jar.path,
    kotlin.resolve("lib/kotlin-stdlib.jar").path)
val resources = out.resolve("resources.apk")
run(tools.resolve("aapt2").path, "link", "-I", platform.path, "--min-sdk-version", "26", "--target-sdk-version", "34",
    "--version-code", "1", "--version-name", "0.1", "--manifest", src.resolve("AndroidManifest.xml").path, "-o", resources.path)
val unsigned = out.resolve("unsigned.apk")
ZipOutputStream(unsigned.outputStream()).use { zip ->
    fun add(name: String, bytes: ByteArray) {
        val entry = ZipEntry(name)
        if (name == "resources.arsc") {
            entry.method = ZipEntry.STORED
            entry.size = bytes.size.toLong()
            entry.crc = CRC32().apply { update(bytes) }.value
        }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }
    listOf(resources, dex).forEach { file -> ZipFile(file).use { archive ->
        archive.entries().asSequence().filterNot { it.isDirectory }.forEach { add(it.name, archive.getInputStream(it).use { stream -> stream.readBytes() }) }
    } }
    libraries.forEach { (abi, lib) -> add("lib/$abi/${lib.name}", lib.readBytes()) }
    add("assets/eureka-root-ca.pem", src.resolve("eureka-root-ca.pem").readBytes())
    add("assets/eureka-gen1-ica.pem", src.resolve("eureka-gen1-ica.pem").readBytes())
    add("assets/licenses/openscreen.txt", prebuilts.resolve("LICENSE.openscreen").readBytes())
    add("assets/licenses/protobuf.txt", prebuilts.resolve("LICENSE.protobuf").readBytes())
    add("assets/licenses/dependencies.txt", prebuilts.resolve("NOTICE.dependencies").readBytes())
}
val aligned = out.resolve("aligned.apk")
val apk = out.resolve("paperplane-openscreen.apk")
run(tools.resolve("zipalign").path, "-f", "4", unsigned.path, aligned.path)
run(tools.resolve("apksigner").path, "sign", "--ks", "${System.getProperty("user.home")}/.android/debug.keystore",
    "--ks-key-alias", "androiddebugkey", "--ks-pass", "pass:android", "--out", apk.path, aligned.path)
run(tools.resolve("apksigner").path, "verify", "--verbose", apk.path)
println(apk)
