package com.myrgic.stage.wear

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.Button
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** The real screen, the size of a small round watch. Leaves a picture of each state in wear/build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w198dp-h198dp-round-watch-xhdpi")
class PetActivityTest {
    private var visit = Robolectric.buildActivity(PetActivity::class.java).setup()
    private val activity get() = visit.get()
    private val pet get() = activity.findViewById<PetView>(R.id.pet)
    private val line get() = activity.findViewById<TextView>(R.id.line).text.toString()
    private val button get() = activity.findViewById<Button>(R.id.button)

    @Test
    fun `a pat, a trip and home again`() {
        assertEquals("Nibbet is looking around.", line)
        assertEquals("Send out", button.text)
        assertEquals("Send to Hearth Isle", button.contentDescription)
        picture("1-home")

        pet.performClick()
        assertEquals("Nibbet leans into your hand.", line)
        assertEquals("Nibbet, joy 72 out of 100, 0 of 5 hearts", pet.contentDescription)
        moments(170)
        picture("2-patted")

        moments(2_000)
        button.performClick()
        assertEquals("Out on Hearth Isle.", line)
        assertEquals("Call back", button.text)
        moments(600)
        picture("3-leaving")

        openedAgain(minutesLater = 130)
        assertEquals("Out on Hearth Isle, 6 finds so far.", line)
        assertEquals("Nibbet is out", pet.contentDescription)
        picture("4-out")
        pet.performClick()
        assertEquals("a pet that is out can't be patted", "Out on Hearth Isle, 6 finds so far.", line)

        button.performClick()
        assertTrue(line, line.startsWith("Home from Hearth Isle with "))
        assertEquals("Send to Palm Cay", button.contentDescription)
        moments(2_000)
        picture("5-home-again")
        visit.pause().resume()
        assertTrue("what it found is still there after the screen went off", line.startsWith("Home from Hearth Isle with "))
        moments(59_000)
        assertTrue(line, line.startsWith("Home from Hearth Isle with "))
        moments(2_000)
        assertTrue(line, line.startsWith("Nibbet is "))

        openedAgain(minutesLater = 7 * 24 * 60)
        assertEquals("Nibbet is half asleep.", line)
    }

    @Test
    fun `it asks for no permission`() {
        val asked = activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        assertEquals(emptyList<String>(), asked.orEmpty().toList())
    }

    private fun moments(millis: Long) = shadowOf(activity.mainLooper).idleFor(Duration.ofMillis(millis))

    /** Closed and opened, as if everything so far had been done so many minutes earlier. */
    private fun openedAgain(minutesLater: Int) {
        visit.pause().stop().destroy()
        val file = File(activity.filesDir, "pet.json")
        file.writeText(file.readText().replace(Regex("\"t\":(\\d+)")) { "\"t\":${it.groupValues[1].toInt() - minutesLater}" })
        visit = Robolectric.buildActivity(PetActivity::class.java).setup()
    }

    private fun picture(name: String) {
        val screen = activity.findViewById<View>(android.R.id.content)
        val bitmap = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
        screen.draw(Canvas(bitmap).apply { drawColor(activity.getColor(R.color.substrate)) })
        val file = File("build/screens/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
