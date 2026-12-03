package dev.hypermind.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

// HyperMind Android app (docs/08-android-app.md). Skeleton: one static screen.
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HyperMindApp() }
    }
}

@Composable
fun HyperMindApp() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text("HyperMind", style = MaterialTheme.typography.headlineMedium)
                Text("Shared team memory. Screens from docs/08-android-app.md are added next.")
            }
        }
    }
}

@Preview
@Composable
private fun HyperMindAppPreview() = HyperMindApp()
