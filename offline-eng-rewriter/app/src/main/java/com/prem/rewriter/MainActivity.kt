package com.prem.rewriter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.prem.rewriter.ui.RewriteScreen
import com.prem.rewriter.ui.RewriteViewModel
import com.prem.rewriter.ui.theme.OfflineEngRewriterTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OfflineEngRewriterTheme {
                val viewModel: RewriteViewModel = viewModel(
                    factory = RewriteViewModel.factory(applicationContext)
                )
                RewriteScreen(viewModel = viewModel)
            }
        }
    }
}
