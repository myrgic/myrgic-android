package com.myrgic.stage.wear

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.util.AtomicFile
import android.widget.Button
import android.widget.TextView
import com.myrgic.stage.core.pet.Finds
import com.myrgic.stage.core.pet.Isle
import com.myrgic.stage.core.pet.PetKeeper
import java.io.File
import java.io.IOException
import java.util.UUID

/** The pet, a line about it, and one button. */
class PetActivity : Activity() {
    private lateinit var keeper: PetKeeper
    private lateinit var pet: PetView
    private lateinit var line: TextView
    private lateinit var button: Button
    private var pats = 0

    // Trips go on while you look, and joy fades.
    private val everyMinute = object : Runnable {
        override fun run() {
            show()
            pet.postDelayed(this, 60_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.pet)
        pet = findViewById(R.id.pet)
        line = findViewById(R.id.line)
        button = findViewById(R.id.button)

        val file = AtomicFile(File(filesDir, "pet.json"))
        keeper = PetKeeper(
            device = deviceName(),
            saved = try { file.readFully().decodeToString() } catch (_: IOException) { null },
            minute = { (System.currentTimeMillis() / 60_000).toInt() },
            save = { text ->
                val out = file.startWrite()
                out.write(text.toByteArray())
                file.finishWrite(out)
            },
        )
        pet.setOnClickListener { pat() }
        button.setOnClickListener { if (keeper.look().trip == null) send() else call() }
    }

    override fun onResume() {
        super.onResume()
        pet.awake = true
        everyMinute.run()
    }

    override fun onPause() {
        pet.awake = false
        pet.removeCallbacks(everyMinute)
        super.onPause()
    }

    private fun pat() {
        if (!keeper.pat()) return
        val words = resources.getStringArray(R.array.patted)
        show(words[pats++ % words.size])
        pet.hop()
    }

    private fun send() {
        keeper.send()
        show()
        pet.walkOff()
    }

    private fun call() {
        val home = keeper.call() ?: return
        show(getString(R.string.home, name(home.trip.to), told(home.finds)))
        pet.walkIn()
    }

    private fun show(words: String? = null) {
        val look = keeper.look()
        pet.show(look)
        val trip = look.trip
        val finds = look.finds
        line.text = words ?: when {
            trip == null || finds == null -> getString(
                when {
                    look.pet.joy >= 70 -> R.string.content
                    look.pet.joy >= 40 -> R.string.about
                    else -> R.string.sleepy
                },
            )
            finds.full -> getString(R.string.out_full, name(trip.to))
            finds.n == 0 -> getString(R.string.out, name(trip.to))
            else -> resources.getQuantityString(R.plurals.out_finds, finds.n, name(trip.to), finds.n)
        }
        button.text = getString(if (trip == null) R.string.send else R.string.call)
        button.contentDescription = if (trip == null) getString(R.string.send_to, name(keeper.nextIsle)) else button.text
    }

    private fun told(finds: Finds): String {
        val all = listOfNotNull(
            finds.shells.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.shells, it, it) },
            getString(R.string.learnt).takeIf { finds.learn > 0 },
            getString(R.string.gift).takeIf { finds.gift > 0 },
        )
        return when (all.size) {
            0 -> getString(R.string.home_nothing)
            1 -> all[0]
            2 -> getString(R.string.two, all[0], all[1])
            else -> getString(R.string.three, all[0], all[1], all[2])
        }
    }

    private fun name(isle: Isle) = getString(
        when (isle) {
            Isle.HEARTH -> R.string.hearth
            Isle.PALM -> R.string.palm
            Isle.PINE -> R.string.pine
            Isle.EMBER -> R.string.ember
            Isle.LANTERN -> R.string.lantern
            Isle.LOOSE -> R.string.loose
        },
    )

    /** This watch's name in the list of acts, made once, so that no two devices ever claim the same act. */
    private fun deviceName(): String {
        val kept = getSharedPreferences("pet", Context.MODE_PRIVATE)
        return kept.getString("device", null)
            ?: "watch-${UUID.randomUUID().toString().take(8)}".also { kept.edit().putString("device", it).apply() }
    }
}
