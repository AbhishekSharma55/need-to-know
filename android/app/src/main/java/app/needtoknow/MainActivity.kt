package app.needtoknow

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.needtoknow.ui.AppViewModel
import app.needtoknow.ui.NeedToKnowApp

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { NeedToKnowApp(viewModel) }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshNetwork()
        viewModel.checkModel()
    }
}
