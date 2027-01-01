package com.obito.autodraw

import android.content.Context
import android.net.Uri
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VyroxProjectStoreTest {
    private lateinit var context: Context
    private lateinit var source: File

    @Before fun setUp() {
        context = org.robolectric.RuntimeEnvironment.getApplication()
        context.getSharedPreferences("vyrox_projects", Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, "vyrox-projects").deleteRecursively()
        source = File(context.cacheDir, "project-source.img").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
    }

    @After fun tearDown() {
        context.getSharedPreferences("vyrox_projects", Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, "vyrox-projects").deleteRecursively()
        source.delete()
    }

    private fun save(name: String) = VyroxProjectStore.save(
        context, Uri.fromFile(source), name, "OUTLINE", "FULL", 70f, 0, 1f,
        0, false, false, 0, false, 0f
    )

    @Test fun savesListsAndRenamesProject() {
        val saved = save("First")
        assertEquals(saved.id, VyroxProjectStore.list(context).single().id)
        VyroxProjectStore.rename(context, saved, "  Updated name  ")
        assertEquals("Updated name", VyroxProjectStore.list(context).single().name)
    }

    @Test fun duplicatesAndDeletesOnlySelectedProject() {
        val first = save("First")
        val copy = VyroxProjectStore.duplicate(context, first)
        val unrelated = save("Unrelated")
        assertEquals(3, VyroxProjectStore.list(context).size)

        VyroxProjectStore.deleteMany(context, setOf(copy.id))
        assertEquals(setOf(first.id, unrelated.id), VyroxProjectStore.list(context).map { it.id }.toSet())
        assertFalse(File(copy.imagePath).exists())
        assertTrue(File(first.imagePath).exists())
        assertTrue(File(unrelated.imagePath).exists())
    }

    @Test fun deleteAllRemovesProjectRecordsAndTheirImages() {
        val first = save("First")
        val copy = VyroxProjectStore.duplicate(context, first)
        VyroxProjectStore.deleteAll(context)

        assertTrue(VyroxProjectStore.list(context).isEmpty())
        assertFalse(File(first.imagePath).exists())
        assertFalse(File(copy.imagePath).exists())
    }

    @Test fun defaultNamesIncreaseMonotonically() {
        assertEquals("Project 1", VyroxProjectStore.nextProjectName(context))
        assertEquals("Project 2", VyroxProjectStore.nextProjectName(context))
    }
}
