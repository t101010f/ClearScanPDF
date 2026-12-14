package com.clearscanner.app.imaging

import android.util.Log
import org.opencv.android.OpenCVLoader

object OpenCvInitializer {
    @Volatile
    private var initialized = false

    @Synchronized
    fun ensureInitialized(): Boolean {
        if (!initialized) {
            initialized = OpenCVLoader.initLocal()
            if (!initialized) Log.e("OpenCvInitializer", "Failed to load OpenCV native library")
        }
        return initialized
    }
}
