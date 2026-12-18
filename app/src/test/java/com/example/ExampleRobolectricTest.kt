package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.data.LocalCreationsRepository
import com.example.localization.StudioLocalization
import com.example.media.BrandOverlayRenderer
import com.example.model.AppLanguage
import com.example.model.CreationItem
import com.example.model.SocialContentResult
import com.example.model.StudioCategory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app resources and localization strings are configured for Janu AI Studio`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Janu AI Studio", appName)
        assertTrue(context.getString(R.string.firestore_database_id).isNotBlank())

        val en = StudioLocalization.get(AppLanguage.ENGLISH)
        val ur = StudioLocalization.get(AppLanguage.URDU)
        assertEquals("Janu AI Studio", en.appTitle)
        assertEquals("جانو اے آئی اسٹوڈیو", ur.appTitle)
    }

    @Test
    fun `local guest repository saves renames and deletes creations`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = LocalCreationsRepository(context)
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val fileName = repo.saveBitmapToLocalFile(bmp, "test_poster")
        assertNotNull(repo.getMediaFile(fileName))

        val saveRes = repo.saveGuestCreation(
            CreationItem(
                title = "Eid Sale Poster",
                category = StudioCategory.POSTER.firestoreValue,
                businessName = "Noor Silk",
                description = "Festive collection",
                localFileName = fileName,
                hasMedia = true
            )
        )
        assertTrue(saveRes.isSuccess)
        val id = saveRes.getOrThrow()

        val afterSave = repo.observeGuestCreations().first()
        assertTrue(afterSave.any { it.id == id && it.title == "Eid Sale Poster" })

        repo.renameGuestCreation(id, "Eid Gold Poster")
        val afterRename = repo.observeGuestCreations().first()
        assertTrue(afterRename.any { it.id == id && it.title == "Eid Gold Poster" })

        repo.deleteGuestCreation(id, fileName)
        val afterDelete = repo.observeGuestCreations().first()
        assertFalse(afterDelete.any { it.id == id })
    }

    @Test
    fun `brand overlay renderer resizes presets and stamps details cleanly`() {
        val src = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val resized = BrandOverlayRenderer.resizeToExactPreset(src, 820, 312)
        assertEquals(820, resized.width)
        assertEquals(312, resized.height)

        val stamped = BrandOverlayRenderer.applyCrispBrandStamp(
            source = resized,
            businessName = "Janu Couture",
            headline = "Grand Launch",
            offer = "25% OFF",
            phone = "+92 300 0000000"
        )
        assertEquals(820, stamped.width)
        assertEquals(312, stamped.height)
    }

    @Test
    fun `social content result formats all sections`() {
        val social = SocialContentResult(
            headline = "Luxury Watches",
            caption = "Timeless craftsmanship.",
            shortPromo = "Flat 20% Off Today",
            productDescription = "Sapphire crystal chronograph.",
            callToAction = "Order Now",
            hashtags = listOf("#Luxury", "#Watches")
        )
        val text = social.toFormattedText()
        assertTrue(text.contains("Luxury Watches"))
        assertTrue(text.contains("#Luxury #Watches"))
    }
}
