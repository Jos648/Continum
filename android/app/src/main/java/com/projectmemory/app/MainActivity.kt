package com.projectmemory.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.lifecycle.ViewModelProvider
import com.projectmemory.app.data.MemoryRepository
import com.projectmemory.app.data.ProjectMemoryDatabase
import com.projectmemory.app.ui.MainViewModel
import com.projectmemory.app.ui.ProjectMemoryApp
import com.projectmemory.app.ui.ProjectMemoryTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val db = ProjectMemoryDatabase.get(applicationContext)
        val repository = MemoryRepository(applicationContext, db)
        val viewModel = ViewModelProvider(
            this,
            MainViewModel.Factory(repository)
        )[MainViewModel::class.java]

        setContent {
            ProjectMemoryTheme {
                Surface {
                    ProjectMemoryApp(viewModel)
                }
            }
        }
    }
}
