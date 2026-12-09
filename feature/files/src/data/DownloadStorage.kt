package tv.airplay.transfer.android

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

internal class DownloadStorage(private val context: Context) {
    private val resolver get()=context.contentResolver
    private val journal=context.getSharedPreferences("transfer_journal",Context.MODE_PRIVATE)
    private val directory get()=File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"Paperplane")
    private val collection get()=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    fun free() = Environment.getExternalStorageDirectory().usableSpace

    fun recover() {
        for ((marker,raw) in journal.all) {
            val target=raw as? String ?: continue
            runCatching {
                if (Build.VERSION.SDK_INT>=29) {
                    val where=if (Build.VERSION.SDK_INT>=30) {
                        "relative_path=? AND owner_package_name=? AND is_pending=1"
                    } else "relative_path=? AND is_pending=1"
                    val args=if (Build.VERSION.SDK_INT>=30) arrayOf("Download/Paperplane/",context.packageName)
                        else arrayOf("Download/Paperplane/")
                    if (target.startsWith("content:")) resolver.delete(Uri.parse(target),where,args)
                    else resolver.delete(collection,"$where AND _display_name=?",args+marker)
                } else File(File(directory,".staging"),marker).delete()
                journal.edit().remove(marker).commit()
            }
        }
    }
    fun create(rawName:String): Staging {
        val name=safeName(rawName)
        val marker="pp-"+UUID.randomUUID()+".part"
        check(journal.edit().putString(marker,"creating").commit())
        val mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.ROOT))
            ?: "application/octet-stream"
        if (Build.VERSION.SDK_INT>=29) {
            val uri=resolver.insert(collection,ContentValues().apply {
                put("_display_name",marker); put("mime_type","application/octet-stream")
                put("relative_path","Download/Paperplane/"); put("is_pending",1)
            }) ?: throw IOException("insert")
            try {
                check(journal.edit().putString(marker,uri.toString()).commit())
                val fd=resolver.openFileDescriptor(uri,"w") ?: throw IOException("open")
                return Staging(ParcelFileDescriptor.AutoCloseOutputStream(fd),marker,uri,null,name,mime)
            } catch(e:Exception) {resolver.delete(uri,"is_pending=1",null); throw e}
        }
        val temp=File(File(directory,".staging").apply { mkdirs() },marker)
        check(temp.createNewFile())
        return Staging(FileOutputStream(temp),marker,null,temp,name,mime)
    }
    inner class Staging(val out:FileOutputStream, private val marker:String, private val uri:Uri?,
        private val temp:File?,private val name:String,private val mime:String) {
        fun flushAndClose() { out.flush(); out.fd.sync(); out.close() }
        fun abort() {
            runCatching { out.close() }
            if (uri!=null) resolver.delete(uri,"is_pending=1",null) else temp?.delete()
            journal.edit().remove(marker).commit()
        }
        fun publish():Pair<String,String> {
            val documentUri = uri
            val result=if (documentUri!=null) {
                check(resolver.update(documentUri,ContentValues().apply {
                    put("_display_name",name); put("mime_type",mime); put("is_pending",0)
                },"is_pending=1",null)==1)
                val actual=runCatching { resolver.query(documentUri,arrayOf("_display_name"),null,null,null)?.use {
                    if(it.moveToFirst()) it.getString(0) else name
                } }.getOrNull() ?: name
                actual to documentUri.toString()
            } else {
                var candidate=File(directory,name)
                var sequence=2
                while (!candidate.createNewFile()) {
                    val dot=name.lastIndexOf('.').takeIf { it>0 } ?: name.length
                    candidate=File(directory,name.take(dot)+" ("+sequence+")"+name.drop(dot))
                    sequence++
                }
                try { Files.move(temp!!.toPath(),candidate.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING) }
                catch(e:Exception) {candidate.delete(); throw e}
                MediaScannerConnection.scanFile(context,arrayOf(candidate.path),arrayOf(mime),null)
                candidate.name to Uri.fromFile(candidate).toString()
            }
            journal.edit().remove(marker).commit()
            return result
        }
    }
    private fun safeName(raw:String): String {
        val base=Normalizer.normalize(raw.replace('\\','/').substringAfterLast('/'),Normalizer.Form.NFC)
            .filter { !it.isISOControl() && Character.getType(it)!=Character.FORMAT.toInt() && it !in ":*?\"<>|" }
            .trim(' ','.').ifEmpty { "Файл" }
        val suffix=base.substringAfterLast('.', "").takeIf { '.' in base && it.length in 1..10 }?.let { ".$it" }.orEmpty()
        val stem=StringBuilder(base.removeSuffix(suffix))
        while ((stem.toString()+suffix).toByteArray().size>200) {
            stem.delete(stem.offsetByCodePoints(stem.length,-1),stem.length)
        }
        return stem.toString()+suffix
    }
}
