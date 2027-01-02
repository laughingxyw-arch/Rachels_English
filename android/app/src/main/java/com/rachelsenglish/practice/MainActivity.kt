package com.rachelsenglish.practice

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle

class MainActivity: ComponentActivity() {
    private lateinit var model: PracticeModel
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream=android.media.AudioManager.STREAM_MUSIC
        updateSystemBars()
        requestHighRefreshRate()
        model=(application as PracticeApplication).model
        setContent { PracticeApp(model) }
    }
    private fun requestHighRefreshRate() {
        val powerSave=(getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode==true
        val attrs=window.attributes
        if(powerSave){
            if(attrs.preferredDisplayModeId!=0||attrs.preferredRefreshRate!=0f){
                attrs.preferredDisplayModeId=0
                attrs.preferredRefreshRate=0f
                window.attributes=attrs
            }
            return
        }
        val activeDisplay=if(Build.VERSION.SDK_INT>=30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
        val currentMode=activeDisplay?.mode?:return
        val bestMode=activeDisplay.supportedModes
            .filter { it.physicalWidth==currentMode.physicalWidth&&it.physicalHeight==currentMode.physicalHeight }
            .maxByOrNull { it.refreshRate }?:currentMode
        if(attrs.preferredDisplayModeId!=bestMode.modeId||attrs.preferredRefreshRate!=bestMode.refreshRate){
            attrs.preferredDisplayModeId=bestMode.modeId
            attrs.preferredRefreshRate=bestMode.refreshRate
            window.attributes=attrs
        }
    }
    private fun updateSystemBars(configuration: android.content.res.Configuration=resources.configuration){
        // During a live configuration callback the decor view can still expose its old
        // Resources. Resolve night mode from the delivered configuration, not the decor.
        val dark=(configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES
        val transparent=android.graphics.Color.TRANSPARENT
        val bars=if(dark)SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent,transparent)
        enableEdgeToEdge(statusBarStyle=bars,navigationBarStyle=bars)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(if(dark)0xff10141b.toInt() else 0xfff7f8fb.toInt()))
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration){super.onConfigurationChanged(newConfig);updateSystemBars(newConfig)}
    override fun onResume(){super.onResume();requestHighRefreshRate();model.foreground(true)}
    override fun onStop(){model.foreground(false);super.onStop()}
}
