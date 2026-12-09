/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.lineageos.breezeparts.speaker

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.preference.Preference
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.MainSwitchPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.breezeparts.R

class ClearSpeakerActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    ClearSpeakerFragment()
                )
                .commit()
        }
    }
}

class ClearSpeakerFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private var mainSwitch: MainSwitchPreference? = null
    private var mediaPlayer: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var remainingSec = 0

    private val tickRunnable = object : Runnable {
        override fun run() {
            remainingSec--
            if (remainingSec <= 0) {
                stopPlayback()
            } else {
                mainSwitch?.title = getString(R.string.clear_speaker_running, remainingSec)
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.clear_speaker_settings, rootKey)
        mainSwitch = findPreference("clear_speaker_switch")
        mainSwitch?.isChecked = false
        mainSwitch?.onPreferenceChangeListener = this
    }

    override fun onPause() {
        stopPlayback()
        super.onPause()
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        if (preference != mainSwitch) return false
        val enable = newValue as Boolean
        return if (enable) {
            startPlayback()
        } else {
            stopPlayback()
            true
        }
    }

    private fun releasePlayer() {
        handler.removeCallbacks(tickRunnable)
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
    }

    private fun startPlayback(): Boolean {
        releasePlayer()
        val ctx = context ?: return false
        return runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                am.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                0
            )
            val afd = resources.openRawResourceFd(R.raw.clear_speaker_sound) ?: return false
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                isLooping = true
                prepare()
                start()
            }
            mediaPlayer = mp
            remainingSec = 30
            mainSwitch?.title = getString(R.string.clear_speaker_running, remainingSec)
            handler.postDelayed(tickRunnable, 1000L)
            true
        }.getOrElse {
            releasePlayer()
            mainSwitch?.isChecked = false
            mainSwitch?.setTitle(R.string.clear_speaker_enable)
            false
        }
    }

    private fun stopPlayback() {
        releasePlayer()
        mainSwitch?.isChecked = false
        mainSwitch?.setTitle(R.string.clear_speaker_enable)
    }
}
