package com.retail.shelf.di

import android.content.Context
import androidx.camera.lifecycle.ProcessCameraProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.ExecutionException
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CameraModule {

    @Provides
    @Singleton
    fun provideCameraProvider(@ApplicationContext context: Context): ProcessCameraProvider {
        val future = ProcessCameraProvider.getInstance(context)
        return try {
            future.get()
        } catch (e: ExecutionException) {
            throw RuntimeException("Failed to get CameraProvider", e)
        } catch (e: InterruptedException) {
            throw RuntimeException("Failed to get CameraProvider", e)
        }
    }
}
