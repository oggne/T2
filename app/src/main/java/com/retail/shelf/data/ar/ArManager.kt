package com.retail.shelf.data.ar

import android.content.Context
import com.google.ar.core.Anchor
import com.google.ar.core.Pose
import com.google.ar.core.Session
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ArManager @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private var session: Session? = null
    
    // Tracking status flow for UI
    private val _arStatus = MutableStateFlow<String>("AR Inactive")
    val arStatus: StateFlow<String> = _arStatus

    fun initializeSession(): Session? {
        if (session == null) {
            try {
                // In a real app we need to check ARCore availability and install status
                session = Session(context)
                _arStatus.value = "Session Created"
            } catch (e: Exception) {
                _arStatus.value = "AR Init Failed: ${e.message}"
                e.printStackTrace()
            }
        }
        return session
    }

    fun createAnchor(pose: Pose): Anchor? {
        return try {
            session?.createAnchor(pose)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun onResume() {
        try {
            session?.resume()
            _arStatus.value = "AR Resumed"
        } catch (e: Exception) {
            _arStatus.value = "AR Resume Failed: ${e.message}"
        }
    }

    fun onPause() {
        session?.pause()
        _arStatus.value = "AR Paused"
    }
}
