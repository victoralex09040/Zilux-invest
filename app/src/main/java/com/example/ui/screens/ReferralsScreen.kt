package com.example.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.EmeraldGreen

/**
 * Dedicated 5th bottom-navigation tab for the Direct Referral Rewards Program.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferralsScreen(
    viewModel: InvestmentViewModel
) {
    val activeUser by viewModel.currentUser.collectAsState()
    var isRefreshing by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("referrals_screen"),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "ZELOX REWARDS",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldGreen,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Referrals & Invites",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (!isRefreshing) {
                                isRefreshing = true
                                viewModel.forceSyncAllFromCloud(showTimeoutFeedback = true) {
                                    isRefreshing = false
                                }
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("referrals_refresh_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh referrals",
                            tint = EmeraldGreen
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DeepObsidian.copy(alpha = 0.72f)
                )
            )
        }
    ) { innerPadding ->
        ZeloxPullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                viewModel.forceSyncAllFromCloud(showTimeoutFeedback = true) {
                    isRefreshing = false
                }
            },
            onTimeout = { isRefreshing = false },
            modifier = Modifier.padding(innerPadding)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                AffiliateReferralSubTab(
                    user = activeUser,
                    viewModel = viewModel
                )
            }
        }
    }
}
