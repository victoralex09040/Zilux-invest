package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.MissionSubmissionStatus
import com.example.data.RewardMission
import com.example.data.RewardMissionCodec
import com.example.data.RewardSubmission
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val UserAmberStatusColor = Color(0xFFFFB300)

@Composable
fun UserMissionsHub(viewModel: InvestmentViewModel) {
    val missions by viewModel.allRewardMissions.collectAsState()
    val submissions by viewModel.userRewardSubmissions.collectAsState()

    var selectedTab by remember { mutableStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }
    var activeSubmitMission by remember { mutableStateOf<RewardMission?>(null) }
    var initialSubmitResponse by remember { mutableStateOf("") }
    var historyFilter by remember { mutableStateOf("ALL") }
    var fullscreenPhotoData by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.forceSyncAllFromCloud(isAdmin = false)
    }

    val activeMissions = remember(missions) { missions.filter { it.isActive } }
    val availableMissions = remember(missions, submissions) {
        RewardMissionCodec.filterAvailableUnattemptedMissions(missions, submissions)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Sync Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "REWARDS MISSION HUB",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "Complete tasks to credit your Main Cash Balance once approved.",
                    color = DarkGreyText,
                    fontSize = 11.sp
                )
            }
            IconButton(
                onClick = {
                    isRefreshing = true
                    viewModel.forceSyncAllFromCloud(isAdmin = false, showTimeoutFeedback = true) {
                        isRefreshing = false
                    }
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("user_missions_refresh_btn")
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        color = GoldAccent,
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh reward missions",
                        tint = GoldAccent
                    )
                }
            }
        }

        // Two-tab User Missions Switcher: Available Tasks & History
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DarkSlateCard)
                .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val availSelected = selectedTab == 0
            Surface(
                onClick = { selectedTab = 0 },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("user_missions_available_tab"),
                shape = RoundedCornerShape(9.dp),
                color = if (availSelected) EmeraldGreen else Color.Transparent
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.TaskAlt,
                        contentDescription = null,
                        tint = if (availSelected) DeepObsidian else DarkGreyText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Available Tasks (${availableMissions.size})",
                        color = if (availSelected) DeepObsidian else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            val historySelected = selectedTab == 1
            Surface(
                onClick = { selectedTab = 1 },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("user_missions_history_tab"),
                shape = RoundedCornerShape(9.dp),
                color = if (historySelected) EmeraldGreen else Color.Transparent
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = if (historySelected) DeepObsidian else DarkGreyText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (submissions.isNotEmpty()) {
                            "History (${submissions.size})"
                        } else {
                            "History"
                        },
                        color = if (historySelected) DeepObsidian else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (selectedTab == 0) {
            if (availableMissions.isEmpty()) {
                val attemptedAllActive = activeMissions.isNotEmpty()
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (attemptedAllActive) Icons.Default.TaskAlt else Icons.Default.AssignmentLate,
                            contentDescription = null,
                            tint = if (attemptedAllActive) EmeraldGreen else GoldAccent,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = if (attemptedAllActive) "All Active Tasks Attempted" else "No Available Tasks Right Now",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (attemptedAllActive) {
                                "Tasks you have already done move to History. To check status or retry an eligible rejected task, open History."
                            } else {
                                "New reward missions published by the administrator will appear here automatically."
                            },
                            color = DarkGreyText,
                            fontSize = 11.sp
                        )
                        if (attemptedAllActive && submissions.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = { selectedTab = 1 },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("user_missions_empty_goto_history_btn"),
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.65f))
                            ) {
                                Text(
                                    text = "OPEN HISTORY (${submissions.size})",
                                    color = GoldAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    availableMissions.forEach { mission ->

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("user_available_mission_card_${mission.missionId}"),
                            colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                            border = BorderStroke(1.dp, BorderColor),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = mission.title,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Reward: +$${String.format(Locale.US, "%,.2f", mission.rewardAmount)} Main Balance",
                                        color = EmeraldGreen,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }

                                Text(
                                    text = mission.description,
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 12.sp
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(DarkSlateCard)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EditNote,
                                        contentDescription = null,
                                        tint = GoldAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "You will enter: ${mission.inputPrompt}",
                                        color = DarkGreyText,
                                        fontSize = 11.sp
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (mission.screenshotsRequired) {
                                            "Screenshots: Required (Max 2)"
                                        } else {
                                            "Screenshots: Optional (Max 2)"
                                        },
                                        color = ElectricBlue,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                Button(
                                    onClick = {
                                        initialSubmitResponse = ""
                                        activeSubmitMission = mission
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("user_mission_action_${mission.missionId}"),
                                    shape = RoundedCornerShape(9.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                                ) {
                                    Text(
                                        text = "START & SUBMIT TASK",
                                        color = DeepObsidian,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // History Tab
            val filteredHistory = remember(submissions, historyFilter) {
                if (historyFilter == "ALL") submissions
                else submissions.filter { it.status.equals(historyFilter, ignoreCase = true) }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val filters = listOf(
                    "ALL" to "All (${submissions.size})",
                    "SUBMITTED" to "Submitted",
                    "PENDING" to "Pending",
                    "APPROVED" to "Approved",
                    "REJECTED" to "Rejected"
                )
                filters.forEach { (code, label) ->
                    val isSel = historyFilter == code
                    FilterChip(
                        selected = isSel,
                        onClick = { historyFilter = code },
                        label = {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GoldAccent,
                            selectedLabelColor = DeepObsidian,
                            containerColor = DarkSlateCard,
                            labelColor = Color.White
                        )
                    )
                }
            }

            if (filteredHistory.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.HistoryToggleOff,
                            contentDescription = null,
                            tint = DarkGreyText,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No Mission History Yet",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Completed and submitted tasks appear here so you can track Pending, Approved, or Rejected outcomes.",
                            color = DarkGreyText,
                            fontSize = 11.sp
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    filteredHistory.forEach { sub ->
                        val statusEnum = MissionSubmissionStatus.fromCode(sub.status)
                        val screenshots = remember(sub.screenshotsJson) {
                            RewardMissionCodec.decodeScreenshots(sub.screenshotsJson)
                        }
                        val matchingActiveMission = activeMissions.firstOrNull { it.missionId == sub.missionId }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                            border = BorderStroke(1.dp, BorderColor),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sub.missionTitle,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "+$${String.format(Locale.US, "%,.2f", sub.rewardAmount)} • Attempt #${sub.attemptCount}",
                                            color = EmeraldGreen,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    MissionStatusChip(
                                        status = statusEnum,
                                        isRestricted = sub.isResubmitRestricted
                                    )
                                }

                                Text(
                                    text = "Updated ${formatMissionTimestamp(sub.updatedAt)}",
                                    color = DarkGreyText,
                                    fontSize = 10.sp
                                )

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(DarkSlateCard)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = sub.inputPromptSnapshot,
                                        color = GoldAccent,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = sub.userResponseText,
                                        color = Color.White,
                                        fontSize = 12.sp
                                    )
                                }

                                if (sub.screenshotsCleared) {
                                    Text(
                                        text = "Proof screenshots (${sub.screenshotsCountAtSubmit}) deleted automatically after admin review.",
                                        color = DarkGreyText,
                                        fontSize = 10.sp
                                    )
                                } else if (screenshots.isNotEmpty()) {
                                    MissionScreenshotThumbnails(
                                        screenshots = screenshots,
                                        onPhotoClick = { fullscreenPhotoData = it }
                                    )
                                }

                                if (sub.adminNote.isNotBlank()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(DarkSlateCard)
                                            .border(1.dp, GoldAccent.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AdminPanelSettings,
                                            contentDescription = null,
                                            tint = GoldAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Admin Note: ${sub.adminNote}",
                                            color = Color.White,
                                            fontSize = 11.sp
                                        )
                                    }
                                }

                                if (statusEnum == MissionSubmissionStatus.REJECTED) {
                                    if (sub.isResubmitRestricted) {
                                        Text(
                                            text = "Resubmission has been restricted by the administrator.",
                                            color = LossRed,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    } else if (matchingActiveMission != null) {
                                        Button(
                                            onClick = {
                                                initialSubmitResponse = sub.userResponseText
                                                activeSubmitMission = matchingActiveMission
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("user_resubmit_${sub.submissionId}"),
                                            shape = RoundedCornerShape(9.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent)
                                        ) {
                                            Text(
                                                text = "UPDATE PROOF & RESUBMIT",
                                                color = DeepObsidian,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = "This task is currently paused or archived and cannot be retried.",
                                            color = DarkGreyText,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeSubmitMission?.let { mission ->
        UserMissionSubmitDialog(
            mission = mission,
            initialResponse = initialSubmitResponse,
            onDismiss = { activeSubmitMission = null },
            onSubmit = { responseText, screenshotUrls ->
                viewModel.submitUserRewardMission(
                    mission = mission,
                    responseText = responseText,
                    screenshotDataUrls = screenshotUrls,
                    onSuccess = {
                        activeSubmitMission = null
                        selectedTab = 1
                    }
                )
            }
        )
    }

    fullscreenPhotoData?.let { dataUrl ->
        FullscreenScreenshotModal(
            dataUrl = dataUrl,
            onDismiss = { fullscreenPhotoData = null }
        )
    }
}

@Composable
private fun UserMissionSubmitDialog(
    mission: RewardMission,
    initialResponse: String,
    onDismiss: () -> Unit,
    onSubmit: (String, List<String>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var responseText by remember(mission.missionId) { mutableStateOf(initialResponse) }
    var screenshots by remember(mission.missionId) { mutableStateOf<List<String>>(emptyList()) }
    var isCompressingPhoto by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    // Zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isCompressingPhoto = true
                localError = null
                val compressed = withContext(Dispatchers.IO) {
                    RewardMissionCodec.compressImageUriToDataUrl(context, uri)
                }
                isCompressingPhoto = false
                if (compressed != null) {
                    if (screenshots.size < RewardMissionCodec.MAX_SCREENSHOTS) {
                        screenshots = screenshots + compressed
                    }
                } else {
                    localError = "Unable to process selected image. Please try another screenshot."
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .heightIn(max = 700.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSlateCard,
            border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "COMPLETE REWARD MISSION",
                            color = EmeraldGreen,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = mission.title,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close mission dialog",
                            tint = Color.White
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(EmeraldGreen.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Approved Credit: +$${String.format(Locale.US, "%,.2f", mission.rewardAmount)} -> Main Cash Balance",
                        color = EmeraldGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = mission.description,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 12.sp
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = mission.inputPrompt,
                        color = GoldAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = responseText,
                        onValueChange = {
                            responseText = it
                            localError = null
                        },
                        placeholder = { Text("Write your answer / verification details here...", fontSize = 12.sp) },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("user_mission_response_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = EmeraldGreen,
                            unfocusedBorderColor = BorderColor,
                            cursorColor = EmeraldGreen,
                            focusedContainerColor = DeepObsidian,
                            unfocusedContainerColor = DeepObsidian
                        )
                    )
                }

                // Screenshots section (max 2)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DeepObsidian)
                        .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (mission.screenshotsRequired) {
                                "Screenshots (Required • ${screenshots.size}/2)"
                            } else {
                                "Screenshots (Optional • ${screenshots.size}/2)"
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (isCompressingPhoto) {
                            CircularProgressIndicator(
                                color = GoldAccent,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }

                    if (screenshots.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            screenshots.forEachIndexed { idx, dataUrl ->
                                val bitmap: ImageBitmap? = remember(dataUrl) {
                                    RewardMissionCodec.decodeDataUrlToBytes(dataUrl)?.let {
                                        BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(105.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(DarkSlateCard)
                                        .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
                                ) {
                                    if (bitmap != null) {
                                        Image(
                                            bitmap = bitmap,
                                            contentDescription = "Selected screenshot ${idx + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            screenshots = screenshots.filterIndexed { i, _ -> i != idx }
                                        },
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(48.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(DeepObsidian.copy(alpha = 0.85f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Remove screenshot ${idx + 1}",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isCompressingPhoto && screenshots.size < RewardMissionCodec.MAX_SCREENSHOTS,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("user_mission_add_screenshot_btn"),
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddPhotoAlternate,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (screenshots.size >= RewardMissionCodec.MAX_SCREENSHOTS) {
                                "Max 2 Screenshots Attached"
                            } else {
                                "Upload Screenshot (${screenshots.size}/2)"
                            },
                            color = ElectricBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                localError?.let { err ->
                    Text(
                        text = err,
                        color = LossRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Button(
                    onClick = {
                        when {
                            responseText.isBlank() -> {
                                localError = "Please complete the required input field above."
                            }
                            mission.screenshotsRequired && screenshots.isEmpty() -> {
                                localError = "Please upload at least 1 screenshot (max 2) before submitting."
                            }
                            else -> onSubmit(responseText, screenshots)
                        }
                    },
                    enabled = !isCompressingPhoto,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("user_mission_submit_btn"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                ) {
                    Text(
                        text = "SUBMIT FOR REVIEW",
                        color = DeepObsidian,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}
