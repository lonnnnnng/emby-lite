package com.yellowgm.emby

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.R
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.offline.OfflineDownloadService
import com.yellowgm.emby.ui.EmbyNavHost
import com.yellowgm.emby.ui.browse.HomeStartupSkeleton
import com.yellowgm.emby.ui.theme.EmbyLiteTheme

class MainActivity : ComponentActivity() {
    private var openDownloads by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openDownloads = intent.action == OfflineDownloadService.OPEN_DOWNLOADS && savedInstanceState == null
        enableEdgeToEdge()
        val container = (application as EmbyApp).container
        setContent {
            EmbyLiteTheme {
                val ready by container.repository.ready.collectAsStateWithLifecycle()
                val session by container.repository.session.collectAsStateWithLifecycle()
                var enteredOffline by rememberSaveable { mutableStateOf(false) }
                if (ready || openDownloads || enteredOffline) {
                    EmbyNavHost(container.repository, container.downloads, openDownloads) {
                        enteredOffline = true
                        openDownloads = false
                    }
                } else if (session != null) {
                    HomeStartupSkeleton(Modifier.fillMaxSize())
                } else {
                    Splash { openDownloads = true }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == OfflineDownloadService.OPEN_DOWNLOADS) openDownloads = true
    }
}

@Composable
private fun Splash(onOpenDownloads: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.align(Alignment.Center).size(40.dp),
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 3.dp,
        )
        IconButton(
            onClick = onOpenDownloads,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) {
            Icon(painterResource(R.drawable.ic_offline_download), contentDescription = "下载")
        }
    }
}
