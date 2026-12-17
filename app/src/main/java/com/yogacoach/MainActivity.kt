package com.yogacoach

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import com.yogacoach.storage.PracticeRepository
import com.yogacoach.ui.navigation.YogaCoachApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val repository = remember { PracticeRepository.create(applicationContext) }
            YogaCoachApp(repository = repository)
        }
    }
}
