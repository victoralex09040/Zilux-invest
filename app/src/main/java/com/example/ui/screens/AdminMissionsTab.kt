package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.FactCheck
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AmberStatusColor = Color(0xFFFFB300)

@Composable
fun AdminMissionsTab(viewModel: InvestmentViewModel) {
    val missions by viewModel.allRewardMissions.collectAsState()
    val submissions by viewModel.allGlobalRewardSubmissions.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.syncAdminMissionSubmissionsFromCloud()
    }

    var selectedSubTab by remember { mutableStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }

    val openReviewCount = remember(submissions) {
        submissions.count {
            val st = MissionSubmissionStatus.fromCode(it.status)
            st == MissionSubmissionStatus.SUBMITTED || st == MissionSubmissionStatus.PENDING
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Two-tab admin mission switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(DarkSlateCard)
                .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val createSelected = selectedSubTab == 0
            Surface(
                onClick = { selectedSubTab = 0 },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("admin_missions_create_tab"),
                shape = RoundedCornerShape(9.dp),
                color = if (createSelected) GoldAccent else Color.Transparent
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AddTask,
                        contentDescription = null,
                        tint = if (createSelected) DeepObsidian else DarkGreyText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Create Task",
                        color = if (createSelected) DeepObsidian else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            val reviewSelected = selectedSubTab == 1
            Surface(
                onClick = {
                    selectedSubTab = 1
                    viewModel.syncAdminMissionSubmissionsFromCloud()
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("admin_missions_review_tab"),
                shape = RoundedCornerShape(9.dp),
                color = if (reviewSelected) GoldAccent else Color.Transparent
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.FactCheck,
                        contentDescription = null,
                        tint = if (reviewSelected) DeepObsidian else DarkGreyText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (openReviewCount > 0) "Review ($openReviewCount)" else "Review",
                        color = if (reviewSelected) DeepObsidian else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (selectedSubTab == 0) {
            AdminCreateTaskSubTab(
                missions = missions,
                viewModel = viewModel
            )
        } else {
            AdminReviewSubmissionsSubTab(
                submissions = submissions,
                isRefreshing = isRefreshing,
                onRefresh = {
                    isRefreshing = true
                    viewModel.syncAdminMissionSubmissionsFromCloud(showTimeoutFeedback = true) {
                        isRefreshing = false
                    }
                },
                viewModel = viewModel
            )
        }
    }
}

@Composable
private fun AdminCreateTaskSubTab(
    missions: List<RewardMission>,
    viewModel: InvestmentViewModel
) {
    var editingMissionId by remember { mutableStateOf<String?>(null) }
    var editingWasActive by remember { mutableStateOf(true) }
    var titleInput by remember { mutableStateOf("") }
    var descriptionInput by remember { mutableStateOf("") }
    var userFieldPromptInput by remember { mutableStateOf("") }
    var screenshotsRequired by remember { mutableStateOf(false) }
    var rewardInput by remember { mutableStateOf("") }
    var missionToDelete by remember { mutableStateOf<RewardMission?>(null) }

    fun resetForm() {
        editingMissionId = null
        editingWasActive = true
        titleInput = ""
        descriptionInput = ""
        userFieldPromptInput = ""
        screenshotsRequired = false
        rewardInput = ""
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (editingMissionId == null) "CREATE REWARD MISSION" else "EDIT REWARD MISSION",
                                color = GoldAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "Approved rewards credit user Main Cash Balance",
                                color = DarkGreyText,
                                fontSize = 11.sp
                            )
                        }
                        if (editingMissionId != null) {
                            TextButton(
                                onClick = { resetForm() },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Cancel Edit", color = LossRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Task Title", fontSize = 12.sp) },
                        placeholder = { Text("e.g. Join Official Zelox Telegram Channel", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_mission_title_input"),
                        colors = adminFieldColors()
                    )

                    OutlinedTextField(
                        value = descriptionInput,
                        onValueChange = { descriptionInput = it },
                        label = { Text("Task Description & Instructions", fontSize = 12.sp) },
                        placeholder = { Text("Explain step-by-step what users must complete...", fontSize = 12.sp) },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_mission_desc_input"),
                        colors = adminFieldColors()
                    )

                    OutlinedTextField(
                        value = userFieldPromptInput,
                        onValueChange = { userFieldPromptInput = it },
                        label = { Text("User Response Field Prompt", fontSize = 12.sp) },
                        placeholder = { Text("Tell users what to enter (e.g. Your Telegram @handle or post link)", fontSize = 12.sp) },
                        singleLine = false,
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_mission_prompt_input"),
                        colors = adminFieldColors()
                    )

                    OutlinedTextField(
                        value = rewardInput,
                        onValueChange = { raw ->
                            rewardInput = raw.filter { it.isDigit() || it == '.' }
                        },
                        label = { Text("Reward Credit Amount ($ USD)", fontSize = 12.sp) },
                        placeholder = { Text("e.g. 15.00", fontSize = 12.sp) },
                        prefix = { Text("$", color = EmeraldGreen, fontWeight = FontWeight.Bold) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_mission_reward_input"),
                        colors = adminFieldColors()
                    )

                    // Screenshot requirement toggle (max 2 screenshots)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeepObsidian)
                            .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (screenshotsRequired) "Screenshots Required (Max 2)" else "Screenshots Optional (Max 2)",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (screenshotsRequired) {
                                    "Users must upload 1–2 screenshots before submitting."
                                } else {
                                    "Users may optionally attach up to 2 proof screenshots."
                                },
                                color = DarkGreyText,
                                fontSize = 10.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(
                            checked = screenshotsRequired,
                            onCheckedChange = { screenshotsRequired = it },
                            modifier = Modifier.testTag("admin_mission_screenshot_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = DeepObsidian,
                                checkedTrackColor = EmeraldGreen,
                                uncheckedThumbColor = DarkGreyText,
                                uncheckedTrackColor = DarkSlateCard
                            )
                        )
                    }

                    Button(
                        onClick = {
                            val rewardVal = rewardInput.toDoubleOrNull() ?: 0.0
                            viewModel.saveAdminRewardMission(
                                existingMissionId = editingMissionId,
                                title = titleInput,
                                description = descriptionInput,
                                inputPrompt = userFieldPromptInput,
                                screenshotsRequired = screenshotsRequired,
                                rewardAmount = rewardVal,
                                isActive = editingWasActive,
                                onSuccess = { resetForm() }
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_mission_save_button"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Publish,
                            contentDescription = null,
                            tint = DeepObsidian,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (editingMissionId == null) "PUBLISH TASK TO USERS" else "SAVE TASK CHANGES",
                            color = DeepObsidian,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PUBLISHED MISSIONS (${missions.size})",
                    color = GoldAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp
                )
            }
        }

        if (missions.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Assignment,
                            contentDescription = null,
                            tint = DarkGreyText,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No Missions Published Yet",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Create a task above to publish it to every user's Rewards Mission tab.",
                            color = DarkGreyText,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        } else {
            items(missions, key = { it.missionId }) { mission ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(
                        1.dp,
                        if (mission.isActive) EmeraldGreen.copy(alpha = 0.35f) else BorderColor
                    ),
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
                                    text = mission.title,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Reward: +$${String.format(Locale.US, "%,.2f", mission.rewardAmount)} -> Main Balance",
                                    color = EmeraldGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (mission.isActive) EmeraldGreen.copy(alpha = 0.16f)
                                        else AmberStatusColor.copy(alpha = 0.16f)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (mission.isActive) "ACTIVE" else "PAUSED",
                                    color = if (mission.isActive) EmeraldGreen else AmberStatusColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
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
                                .background(DeepObsidian)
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
                                text = "Field prompt: ${mission.inputPrompt}",
                                color = DarkGreyText,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = if (mission.screenshotsRequired) {
                                "Proof photos: Required (up to 2 screenshots)"
                            } else {
                                "Proof photos: Optional (up to 2 screenshots)"
                            },
                            color = ElectricBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    editingMissionId = mission.missionId
                                    editingWasActive = mission.isActive
                                    titleInput = mission.title
                                    descriptionInput = mission.description
                                    userFieldPromptInput = mission.inputPrompt
                                    screenshotsRequired = mission.screenshotsRequired
                                    rewardInput = String.format(Locale.US, "%.2f", mission.rewardAmount)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_edit_mission_${mission.missionId}"),
                                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f))
                            ) {
                                Text("Edit", color = ElectricBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = { viewModel.toggleAdminRewardMissionActive(mission) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_toggle_mission_${mission.missionId}"),
                                border = BorderStroke(
                                    1.dp,
                                    (if (mission.isActive) AmberStatusColor else EmeraldGreen).copy(alpha = 0.6f)
                                )
                            ) {
                                Text(
                                    text = if (mission.isActive) "Pause" else "Activate",
                                    color = if (mission.isActive) AmberStatusColor else EmeraldGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedButton(
                                onClick = { missionToDelete = mission },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_delete_mission_${mission.missionId}"),
                                border = BorderStroke(1.dp, LossRed.copy(alpha = 0.6f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete mission",
                                    tint = LossRed,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    missionToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { missionToDelete = null },
            containerColor = DarkSlateCard,
            title = {
                Text("Delete Mission?", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Remove \"${target.title}\" from available tasks? Users who already submitted proof will retain their history records.",
                    color = DarkGreyText,
                    fontSize = 12.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteAdminRewardMission(target)
                        missionToDelete = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed)
                ) {
                    Text("Delete", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { missionToDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = DarkGreyText)
                }
            }
        )
    }
}

@Composable
private fun AdminReviewSubmissionsSubTab(
    submissions: List<RewardSubmission>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    viewModel: InvestmentViewModel
) {
    var selectedFilter by remember { mutableStateOf("ALL") }
    var inspectingSubmissionId by remember { mutableStateOf<String?>(null) }

    val filtered = remember(submissions, selectedFilter) {
        if (selectedFilter == "ALL") submissions
        else submissions.filter { it.status.equals(selectedFilter, ignoreCase = true) }
    }

    val liveInspecting = remember(submissions, inspectingSubmissionId) {
        inspectingSubmissionId?.let { id -> submissions.firstOrNull { it.submissionId == id } }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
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
                    val isSel = selectedFilter == code
                    FilterChip(
                        selected = isSel,
                        onClick = { selectedFilter = code },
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

            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("admin_review_refresh_btn")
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
                        contentDescription = "Refresh submissions",
                        tint = GoldAccent
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Inbox,
                        contentDescription = null,
                        tint = DarkGreyText,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = "No Submissions Found",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Submitted user proofs will appear here for review.",
                        color = DarkGreyText,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filtered, key = { it.submissionId }) { sub ->
                    val statusEnum = MissionSubmissionStatus.fromCode(sub.status)
                    val screenshots = remember(sub.screenshotsJson) {
                        RewardMissionCodec.decodeScreenshots(sub.screenshotsJson)
                    }
                    Card(
                        onClick = {
                            inspectingSubmissionId = sub.submissionId
                            viewModel.openSubmissionForAdminReview(sub.submissionId)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_review_card_${sub.submissionId}"),
                        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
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
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = sub.missionTitle,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "@${sub.username} • Attempt #${sub.attemptCount} • +$${String.format(Locale.US, "%,.2f", sub.rewardAmount)}",
                                        color = EmeraldGreen,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                MissionStatusChip(status = statusEnum, isRestricted = sub.isResubmitRestricted)
                            }

                            Text(
                                text = sub.userResponseText,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        sub.screenshotsCleared -> "Screenshots cleared after review"
                                        screenshots.isNotEmpty() -> "${screenshots.size} screenshot(s) attached"
                                        else -> "No screenshots attached"
                                    },
                                    color = if (sub.screenshotsCleared) DarkGreyText else ElectricBlue,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = if (statusEnum == MissionSubmissionStatus.SUBMITTED) "Tap to Open & Review" else "View Details",
                                    color = GoldAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (liveInspecting != null) {
        AdminMissionInspectDialog(
            submission = liveInspecting,
            onDismiss = { inspectingSubmissionId = null },
            viewModel = viewModel
        )
    }
}

@Composable
private fun AdminMissionInspectDialog(
    submission: RewardSubmission,
    onDismiss: () -> Unit,
    viewModel: InvestmentViewModel
) {
    val statusEnum = MissionSubmissionStatus.fromCode(submission.status)
    val screenshots = remember(submission.screenshotsJson) {
        RewardMissionCodec.decodeScreenshots(submission.screenshotsJson)
    }
    var adminNote by remember(submission.submissionId) { mutableStateOf(submission.adminNote) }
    var restrictResubmit by remember(submission.submissionId) { mutableStateOf(submission.isResubmitRestricted) }
    var fullscreenPhotoData by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 580.dp)
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(16.dp),
            color = DarkSlateCard,
            border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.4f))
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
                            text = "REVIEW MISSION PROOF",
                            color = GoldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = submission.missionTitle,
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
                            contentDescription = "Close review dialog",
                            tint = Color.White
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "@${submission.username} • +$${String.format(Locale.US, "%,.2f", submission.rewardAmount)}",
                        color = EmeraldGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    MissionStatusChip(status = statusEnum, isRestricted = submission.isResubmitRestricted)
                }

                Text(
                    text = "Submitted ${formatMissionTimestamp(submission.submittedAt)} • Updated ${formatMissionTimestamp(submission.updatedAt)}",
                    color = DarkGreyText,
                    fontSize = 10.sp
                )

                // User Write-up Box
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DeepObsidian)
                        .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Prompt: ${submission.inputPromptSnapshot}",
                        color = GoldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = submission.userResponseText,
                        color = Color.White,
                        fontSize = 13.sp
                    )
                }

                // Screenshots section
                Text(
                    text = "UPLOADED SCREENSHOTS",
                    color = DarkGreyText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                if (submission.screenshotsCleared) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeepObsidian)
                            .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = null,
                            tint = DarkGreyText,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "All uploaded screenshots (${submission.screenshotsCountAtSubmit}) were automatically deleted after the final decision to preserve storage.",
                            color = DarkGreyText,
                            fontSize = 11.sp
                        )
                    }
                } else if (screenshots.isEmpty()) {
                    Text(
                        text = "No screenshots were uploaded for this optional mission.",
                        color = DarkGreyText,
                        fontSize = 12.sp
                    )
                } else {
                    MissionScreenshotThumbnails(
                        screenshots = screenshots,
                        onPhotoClick = { fullscreenPhotoData = it }
                    )
                }

                val isFinalizedApproved = statusEnum == MissionSubmissionStatus.APPROVED || submission.payoutCredited

                if (!isFinalizedApproved) {
                    OutlinedTextField(
                        value = adminNote,
                        onValueChange = { adminNote = it },
                        label = { Text("Admin Review Note / Feedback (Optional)", fontSize = 12.sp) },
                        placeholder = { Text("Add a note for the user (shown in alerts & history)", fontSize = 12.sp) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_review_note_input"),
                        colors = adminFieldColors()
                    )

                    // Restrict resubmission toggle when rejecting
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeepObsidian)
                            .border(1.dp, LossRed.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Restrict user from resubmitting",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (restrictResubmit) {
                                    "If rejected, @${submission.username} will be blocked from retrying this task."
                                } else {
                                    "If rejected, user will be allowed to fix and resubmit this task."
                                },
                                color = DarkGreyText,
                                fontSize = 10.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(
                            checked = restrictResubmit,
                            onCheckedChange = { restrictResubmit = it },
                            modifier = Modifier.testTag("admin_restrict_resubmit_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = LossRed,
                                uncheckedThumbColor = DarkGreyText,
                                uncheckedTrackColor = DarkSlateCard
                            )
                        )
                    }

                    Text(
                        text = "Approving or rejecting immediately deletes uploaded screenshots to save storage.",
                        color = DarkGreyText,
                        fontSize = 10.sp
                    )

                    Button(
                        onClick = {
                            viewModel.approveMissionSubmission(
                                submissionId = submission.submissionId,
                                adminNote = adminNote,
                                onSuccess = onDismiss
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_approve_mission_btn"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = DeepObsidian,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "APPROVE & CREDIT $${String.format(Locale.US, "%,.2f", submission.rewardAmount)}",
                            color = DeepObsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.leaveMissionSubmissionPending(
                                    submissionId = submission.submissionId,
                                    adminNote = adminNote,
                                    onSuccess = onDismiss
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("admin_pending_mission_btn"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AmberStatusColor.copy(alpha = 0.7f))
                        ) {
                            Text(
                                text = "Leave Pending",
                                color = AmberStatusColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Button(
                            onClick = {
                                viewModel.rejectMissionSubmission(
                                    submissionId = submission.submissionId,
                                    adminNote = adminNote,
                                    restrictResubmit = restrictResubmit,
                                    onSuccess = onDismiss
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("admin_reject_mission_btn"),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = LossRed)
                        ) {
                            Text(
                                text = "Reject",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    if (submission.adminNote.isNotBlank()) {
                        Text(
                            text = "Admin Note: ${submission.adminNote}",
                            color = Color.White,
                            fontSize = 12.sp
                        )
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BorderColor)
                    ) {
                        Text("Close", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    fullscreenPhotoData?.let { dataUrl ->
        FullscreenScreenshotModal(
            dataUrl = dataUrl,
            onDismiss = { fullscreenPhotoData = null }
        )
    }
}

@Composable
internal fun MissionStatusChip(
    status: MissionSubmissionStatus,
    isRestricted: Boolean = false
) {
    val (bgColor, fgColor, label) = when {
        status == MissionSubmissionStatus.REJECTED && isRestricted -> Triple(
            LossRed.copy(alpha = 0.18f),
            LossRed,
            "REJECTED • RESTRICTED"
        )
        status == MissionSubmissionStatus.APPROVED -> Triple(
            EmeraldGreen.copy(alpha = 0.18f),
            EmeraldGreen,
            "APPROVED"
        )
        status == MissionSubmissionStatus.PENDING -> Triple(
            AmberStatusColor.copy(alpha = 0.18f),
            AmberStatusColor,
            "PENDING REVIEW"
        )
        status == MissionSubmissionStatus.REJECTED -> Triple(
            LossRed.copy(alpha = 0.18f),
            LossRed,
            "REJECTED"
        )
        else -> Triple(
            ElectricBlue.copy(alpha = 0.18f),
            ElectricBlue,
            "SUBMITTED"
        )
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = fgColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
internal fun MissionScreenshotThumbnails(
    screenshots: List<String>,
    onPhotoClick: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        screenshots.forEachIndexed { index, dataUrl ->
            val bitmap: ImageBitmap? = remember(dataUrl) {
                val bytes = RewardMissionCodec.decodeDataUrlToBytes(dataUrl)
                bytes?.let {
                    BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(110.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(DeepObsidian)
                    .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                    .clickable { onPhotoClick(dataUrl) },
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "Mission proof screenshot ${index + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = "Screenshot ${index + 1}",
                        color = DarkGreyText,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun FullscreenScreenshotModal(
    dataUrl: String,
    onDismiss: () -> Unit
) {
    val bitmap: ImageBitmap? = remember(dataUrl) {
        val bytes = RewardMissionCodec.decodeDataUrlToBytes(dataUrl)
        bytes?.let {
            BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .clickable(onClick = onDismiss)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Fullscreen mission screenshot preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(DarkSlateCard.copy(alpha = 0.85f))
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close fullscreen preview",
                    tint = Color.White
                )
            }
        }
    }
}

internal fun formatMissionTimestamp(ts: Long): String {
    if (ts <= 0L) return "Recently"
    return try {
        SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.US).format(Date(ts))
    } catch (_: Throwable) {
        "Recently"
    }
}

@Composable
private fun adminFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = GoldAccent,
    unfocusedBorderColor = BorderColor,
    focusedLabelColor = GoldAccent,
    unfocusedLabelColor = DarkGreyText,
    cursorColor = GoldAccent,
    focusedContainerColor = DeepObsidian,
    unfocusedContainerColor = DeepObsidian
)
