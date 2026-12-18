package com.example.core.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileInputStream

object MediaStoreExporter {

    fun exportToGalleryOrDownloads(
        context: Context,
        sourceFile: File,
        category: String,
        customTreeUriString: String? = null
    ): String? {
        if (!sourceFile.exists() || !sourceFile.isFile) return null
        val ext = sourceFile.extension.lowercase()
        val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (category) {
                "AUDIO" -> "audio/*"
                "IMAGE" -> "image/*"
                else -> "video/mp4"
            }

        // If user selected a custom SAF folder via OpenDocumentTree, export there first
        if (!customTreeUriString.isNullOrBlank()) {
            val safResult = exportToSafTree(context, sourceFile, mimeType, customTreeUriString)
            if (safResult != null) return safResult
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = when {
                mimeType.startsWith("video/") -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                mimeType.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                mimeType.startsWith("image/") -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val relDir = when {
                mimeType.startsWith("video/") -> "${Environment.DIRECTORY_MOVIES}/MediaX"
                mimeType.startsWith("audio/") -> "${Environment.DIRECTORY_MUSIC}/MediaX"
                mimeType.startsWith("image/") -> "${Environment.DIRECTORY_PICTURES}/MediaX"
                else -> "${Environment.DIRECTORY_DOWNLOADS}/MediaX"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            return runCatching {
                val resolver = context.contentResolver
                val uri = resolver.insert(collection, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            }.getOrNull()
        }

        return null
    }

    private fun exportToSafTree(
        context: Context,
        sourceFile: File,
        mimeType: String,
        treeUriString: String
    ): String? {
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val docId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val createdUri = android.provider.DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                mimeType,
                sourceFile.name
            ) ?: return null
            context.contentResolver.openOutputStream(createdUri)?.use { out ->
                FileInputStream(sourceFile).use { input -> input.copyTo(out) }
            }
            createdUri.toString()
        }.getOrNull()
    }
}
