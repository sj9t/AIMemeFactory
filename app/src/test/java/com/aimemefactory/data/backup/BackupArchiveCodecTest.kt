package com.aimemefactory.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveCodecTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `writeArchive and readArchive roundtrip manifest and media files`() {
        val mediaRoot = tempFolder.newFolder("media")
        val projDir = File(mediaRoot, "projects/p1").apply { mkdirs() }
        File(projDir, "base.jpg").writeText("fake-image-bytes")

        val manifest = BackupManifest(
            exportedAtEpochMs = 123456L,
            projects = listOf(
                BackupProjectRecord(
                    id = "p1",
                    title = "Chai Meme",
                    documentJson = "{}",
                    thumbnailRelativePath = null,
                    lastTemplateId = null,
                    layerCount = 1,
                    createdAtEpochMs = 100L,
                    updatedAtEpochMs = 200L,
                ),
            ),
            editHistory = emptyList(),
            customTemplates = emptyList(),
        )

        val zipOut = ByteArrayOutputStream()
        BackupArchiveCodec.writeArchive(
            outputStream = zipOut,
            manifest = manifest,
            mediaRootDir = mediaRoot,
            referencedRelativePaths = setOf("projects/p1/base.jpg"),
        )

        val staging = tempFolder.newFolder("staging")
        val extracted = BackupArchiveCodec.readArchive(
            inputStream = ByteArrayInputStream(zipOut.toByteArray()),
            stagingDir = staging,
        )

        assertEquals(1, extracted.manifest.projects.size)
        assertEquals("Chai Meme", extracted.manifest.projects.first().title)
        val restoredFile = File(extracted.stagingMediaDir, "projects/p1/base.jpg")
        assertTrue(restoredFile.exists())
        assertEquals("fake-image-bytes", restoredFile.readText())
    }

    @Test(expected = SecurityException::class)
    fun `readArchive blocks Zip-Slip path traversal entries`() {
        val maliciousZip = ByteArrayOutputStream()
        ZipOutputStream(maliciousZip).use { zip ->
            zip.putNextEntry(ZipEntry("media/../../evil.txt"))
            zip.write("pwned".toByteArray())
            zip.closeEntry()
        }

        val staging = tempFolder.newFolder("staging_evil")
        BackupArchiveCodec.readArchive(
            inputStream = ByteArrayInputStream(maliciousZip.toByteArray()),
            stagingDir = staging,
        )
    }
}
