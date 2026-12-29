package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.SupportConversationMessage
import com.example.data.SupportLookupError
import com.example.ui.InvestmentViewModel
import com.example.ui.SupportMessagePhotoState
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray

@Composable
fun AdminSupportConversationsTab(
    viewModel: InvestmentViewModel
) {
    val uiState by viewModel.supportConversationsUiState.collectAsState()
    val focusManager = LocalFocusManager.current
    val gatewayBaseUrl = remember { viewModel.getGatewayBaseUrl() }

    var showGatewaySignInDialog by remember { mutableStateOf(false) }
    var previewPhotoBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshGatewaySessionStatus()
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Header & Secure Gateway Session Card
            item(key = "header_session_card") {
                SupportSessionAndSearchCard(
                    ticketIdInput = uiState.ticketIdInput,
                    isLoading = uiState.isLoading,
                    hasGatewaySession = uiState.hasGatewaySession,
                    onTicketInputChange = { viewModel.updateSupportTicketIdInput(it) },
                    onLookupTicket = {
                        focusManager.clearFocus()
                        viewModel.fetchSupportConversation()
                    },
                    onClearSearch = {
                        focusManager.clearFocus()
                        viewModel.clearSupportConversationSearch()
                    },
                    onOpenGatewaySignIn = {
                        viewModel.clearGatewaySignInError()
                        showGatewaySignInDialog = true
                    },
                    onClearSession = { viewModel.clearGatewayAdminSession() }
                )
            }

            // 2. Top-level error banner (Unauthorized, MissingTicket, Unavailable, Validation)
            uiState.error?.let { err ->
                item(key = "lookup_error_banner") {
                    SupportErrorBanner(
                        error = err,
                        onOpenGatewaySignIn = {
                            viewModel.clearGatewaySignInError()
                            showGatewaySignInDialog = true
                        },
                        onRetry = { viewModel.fetchSupportConversation() }
                    )
                }
            }

            // 3. Loading indicator for initial ticket fetch
            if (uiState.isLoading) {
                item(key = "loading_ticket_card") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("support_loading_indicator"),
                        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                        border = BorderStroke(1.dp, BorderColor),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = EmeraldGreen,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "Retrieving ticket conversation from gateway...",
                                color = SilverGray,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            // 4. historyIncomplete warning banner
            if (uiState.historyIncomplete && uiState.activeTicketId != null) {
                item(key = "history_incomplete_warning") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("support_history_incomplete_warning"),
                        colors = CardDefaults.cardColors(
                            containerColor = GoldAccent.copy(alpha = 0.12f)
                        ),
                        border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.65f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Incomplete history warning",
                                tint = GoldAccent,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "History Incomplete",
                                    color = GoldAccent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = "The gateway flagged that part of this ticket's message history may be missing or archived. Some earlier or intermediate messages might not appear.",
                                    color = SilverGray,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }
                }
            }

            // 5. Loaded Ticket Summary Header
            val activeTicketId = uiState.activeTicketId
            if (activeTicketId != null) {
                item(key = "ticket_summary_$activeTicketId") {
                    TicketSummaryCard(
                        ticketId = activeTicketId,
                        status = uiState.status ?: "UNKNOWN",
                        topic = uiState.topic ?: "General Support",
                        loadedMessageCount = uiState.messages.size,
                        hasMorePages = !uiState.nextCursor.isNullOrBlank()
                    )
                }

                if (uiState.messages.isEmpty() && !uiState.isLoading) {
                    item(key = "empty_messages_card") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                            border = BorderStroke(1.dp, BorderColor),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Forum,
                                    contentDescription = null,
                                    tint = DarkGreyText,
                                    modifier = Modifier.size(26.dp)
                                )
                                Text(
                                    text = "No messages recorded on this ticket yet.",
                                    color = SilverGray,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = uiState.messages,
                        key = { index, msg -> "${activeTicketId}_${msg.id}_$index" }
                    ) { index, message ->
                        val photoKey = message.updateId?.let { updateId ->
                            viewModel.supportPhotoKey(activeTicketId, updateId)
                        }
                        val photoState = photoKey?.let { uiState.photoStates[it] }

                        if (message.photoAvailable && !message.updateId.isNullOrBlank() && photoState == null) {
                            LaunchedEffect(activeTicketId, message.updateId) {
                                viewModel.loadSupportMessagePhoto(
                                    ticketId = activeTicketId,
                                    updateId = message.updateId
                                )
                            }
                        }

                        SupportMessageCard(
                            orderNumber = index + 1,
                            message = message,
                            photoState = photoState,
                            onRetryPhoto = {
                                if (!message.updateId.isNullOrBlank()) {
                                    viewModel.loadSupportMessagePhoto(
                                        ticketId = activeTicketId,
                                        updateId = message.updateId,
                                        forceRetry = true
                                    )
                                }
                            },
                            onOpenGatewaySignIn = {
                                viewModel.clearGatewaySignInError()
                                showGatewaySignInDialog = true
                            },
                            onPreviewPhoto = { bitmap -> previewPhotoBitmap = bitmap }
                        )
                    }
                }

                // 6. Pagination Footer (nextCursor -> after query parameter)
                val nextCursor = uiState.nextCursor
                if (!nextCursor.isNullOrBlank() || uiState.paginationError != null) {
                    item(key = "pagination_footer") {
                        SupportPaginationFooter(
                            hasNextCursor = !nextCursor.isNullOrBlank(),
                            isLoadingMore = uiState.isLoadingMore,
                            paginationError = uiState.paginationError,
                            onLoadMore = { viewModel.loadMoreSupportMessages() },
                            onOpenGatewaySignIn = {
                                viewModel.clearGatewaySignInError()
                                showGatewaySignInDialog = true
                            }
                        )
                    }
                }
            } else if (!uiState.isLoading && uiState.error == null) {
                item(key = "empty_prompt_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DarkSlateCard.copy(alpha = 0.7f)),
                        border = BorderStroke(1.dp, BorderColor),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = GoldAccent,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "Enter a Full Support Ticket ID",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "Sign in with your gateway admin key above, enter the exact full ticket ID, and retrieve the ordered conversation and attached photos. Ticket inspection is read-only.",
                                color = DarkGreyText,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            }
        }
    }

    if (showGatewaySignInDialog) {
        GatewayAdminKeySignInDialog(
            gatewayBaseUrl = gatewayBaseUrl,
            isSigningIn = uiState.isSigningInGateway,
            signInError = uiState.gatewaySignInError,
            onDismiss = {
                viewModel.clearGatewaySignInError()
                showGatewaySignInDialog = false
            },
            onSubmitAdminKey = { adminKey ->
                viewModel.signInGatewayAdminWithKey(adminKey) {
                    showGatewaySignInDialog = false
                    viewModel.resetUnauthorizedSupportPhotos()
                    if (uiState.ticketIdInput.isNotBlank() && uiState.activeTicketId == null && uiState.error is SupportLookupError.Unauthorized) {
                        viewModel.fetchSupportConversation()
                    } else if (uiState.activeTicketId != null && uiState.paginationError is SupportLookupError.Unauthorized) {
                        viewModel.loadMoreSupportMessages()
                    }
                }
            }
        )
    }

    previewPhotoBitmap?.let { bitmap ->
        SupportPhotoZoomDialog(
            bitmap = bitmap,
            onDismiss = { previewPhotoBitmap = null }
        )
    }
}

@Composable
private fun SupportSessionAndSearchCard(
    ticketIdInput: String,
    isLoading: Boolean,
    hasGatewaySession: Boolean,
    onTicketInputChange: (String) -> Unit,
    onLookupTicket: () -> Unit,
    onClearSearch: () -> Unit,
    onOpenGatewaySignIn: () -> Unit,
    onClearSession: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, BorderColor),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(ElectricBlue.copy(alpha = 0.16f))
                            .border(1.dp, ElectricBlue.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Forum,
                            contentDescription = "Support Conversations",
                            tint = ElectricBlue,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "SUPPORT CONVERSATIONS",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "Gateway Ticket Audit Log",
                            color = DarkGreyText,
                            fontSize = 11.sp
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (hasGatewaySession) {
                        EmeraldGreen.copy(alpha = 0.14f)
                    } else {
                        GoldAccent.copy(alpha = 0.14f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (hasGatewaySession) EmeraldGreen.copy(alpha = 0.5f) else GoldAccent.copy(alpha = 0.5f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (hasGatewaySession) Icons.Default.CheckCircle else Icons.Default.Lock,
                            contentDescription = if (hasGatewaySession) "Session connected" else "Session required",
                            tint = if (hasGatewaySession) EmeraldGreen else GoldAccent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (hasGatewaySession) "Session Active" else "Sign-In Needed",
                            color = if (hasGatewaySession) EmeraldGreen else GoldAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Runtime Gateway Session Controls (POST /api/admin/session)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasGatewaySession) {
                    OutlinedButton(
                        onClick = onOpenGatewaySignIn,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("support_session_connect_btn"),
                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Switch Admin Key",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onClearSession,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, LossRed.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .testTag("support_session_clear_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Sign out gateway session",
                            tint = LossRed,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Button(
                        onClick = onOpenGatewaySignIn,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("support_session_connect_btn"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricBlue,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Sign In with Admin Key",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = BorderColor)

            // Full Ticket ID Search Field
            OutlinedTextField(
                value = ticketIdInput,
                onValueChange = onTicketInputChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("support_ticket_id_input"),
                singleLine = true,
                label = { Text("Full Support Ticket ID", fontSize = 12.sp) },
                placeholder = { Text("e.g. SUP-2026-849201-ABCD", fontSize = 12.sp, color = DarkGreyText) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = GoldAccent
                    )
                },
                trailingIcon = {
                    if (ticketIdInput.isNotEmpty()) {
                        IconButton(onClick = onClearSearch) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear ticket ID",
                                tint = SilverGray
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onLookupTicket() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = EmeraldGreen,
                    unfocusedBorderColor = BorderColor,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedLabelColor = EmeraldGreen,
                    unfocusedLabelColor = SilverGray,
                    cursorColor = EmeraldGreen,
                    focusedContainerColor = DeepObsidian,
                    unfocusedContainerColor = DeepObsidian
                ),
                shape = RoundedCornerShape(10.dp)
            )

            Button(
                onClick = onLookupTicket,
                enabled = !isLoading && ticketIdInput.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("support_ticket_lookup_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldGreen,
                    contentColor = DeepObsidian,
                    disabledContainerColor = BorderColor,
                    disabledContentColor = DarkGreyText
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = DeepObsidian,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("RETRIEVING...", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                } else {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("RETRIEVE CONVERSATION", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun SupportErrorBanner(
    error: SupportLookupError,
    onOpenGatewaySignIn: () -> Unit,
    onRetry: () -> Unit
) {
    val (title, detail, tint, icon, tag) = when (error) {
        is SupportLookupError.Unauthorized -> ErrorVisualSpec(
            title = "Gateway Session Unauthorized",
            detail = error.message,
            tint = LossRed,
            icon = Icons.Default.Lock,
            tag = "support_error_unauthorized"
        )
        is SupportLookupError.MissingTicket -> ErrorVisualSpec(
            title = "Ticket Not Found",
            detail = error.message,
            tint = GoldAccent,
            icon = Icons.Default.SearchOff,
            tag = "support_error_not_found"
        )
        is SupportLookupError.Unavailable -> ErrorVisualSpec(
            title = "Support Service Unavailable",
            detail = error.message,
            tint = LossRed,
            icon = Icons.Default.CloudOff,
            tag = "support_error_unavailable"
        )
        is SupportLookupError.Validation -> ErrorVisualSpec(
            title = "Invalid Ticket ID",
            detail = error.message,
            tint = GoldAccent,
            icon = Icons.Default.Warning,
            tag = "support_error_validation"
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        colors = CardDefaults.cardColors(containerColor = tint.copy(alpha = 0.11f)),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = title,
                        color = tint,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = detail,
                        color = SilverGray,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }

            if (error is SupportLookupError.Unauthorized) {
                Button(
                    onClick = onOpenGatewaySignIn,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("support_gateway_signin_btn"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricBlue,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign In with Admin Key", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else if (error is SupportLookupError.Unavailable) {
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("support_retry_btn"),
                    border = BorderStroke(1.dp, tint.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Retry Lookup", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private data class ErrorVisualSpec(
    val title: String,
    val detail: String,
    val tint: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val tag: String
)

@Composable
private fun TicketSummaryCard(
    ticketId: String,
    status: String,
    topic: String,
    loadedMessageCount: Int,
    hasMorePages: Boolean
) {
    val statusColor = when (status.trim().uppercase()) {
        "OPEN", "ACTIVE", "IN_PROGRESS", "PENDING" -> EmeraldGreen
        "RESOLVED", "CLOSED" -> SilverGray
        "ESCALATED", "URGENT" -> LossRed
        else -> GoldAccent
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("support_ticket_summary_card"),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TICKET ID",
                        color = DarkGreyText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = ticketId,
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = status.uppercase(),
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            HorizontalDivider(color = BorderColor)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TOPIC",
                        color = DarkGreyText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = topic,
                        color = SilverGray,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = if (hasMorePages) {
                        "$loadedMessageCount+ messages"
                    } else {
                        "$loadedMessageCount message${if (loadedMessageCount == 1) "" else "s"}"
                    },
                    color = GoldAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun SupportMessageCard(
    orderNumber: Int,
    message: SupportConversationMessage,
    photoState: SupportMessagePhotoState?,
    onRetryPhoto: () -> Unit,
    onOpenGatewaySignIn: () -> Unit,
    onPreviewPhoto: (ImageBitmap) -> Unit
) {
    val isAdminSender = message.sender.contains("admin", ignoreCase = true) ||
        message.sender.contains("agent", ignoreCase = true) ||
        message.sender.contains("support", ignoreCase = true) ||
        message.sender.contains("staff", ignoreCase = true)

    val accentColor = if (isAdminSender) ElectricBlue else EmeraldGreen

    val deliveryColor = when (message.deliveryStatus.trim().uppercase()) {
        "DELIVERED", "READ", "SEEN", "SENT" -> EmeraldGreen
        "PENDING", "QUEUED", "SENDING" -> GoldAccent
        "FAILED", "ERROR", "UNDELIVERABLE" -> LossRed
        else -> SilverGray
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("support_message_card_$orderNumber"),
        colors = CardDefaults.cardColors(containerColor = DeepObsidian),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Row: Sequence + Sender + Delivery Status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = accentColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "#$orderNumber",
                            color = accentColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Text(
                        text = message.sender,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = deliveryColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, deliveryColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = message.deliveryStatus.uppercase(),
                        color = deliveryColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Message Body
            Text(
                text = message.text.ifBlank { "(No text body)" },
                color = if (message.text.isBlank()) DarkGreyText else Color.White,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )

            // Authenticated Photo Attachment (when photoAvailable == true)
            if (message.photoAvailable) {
                SupportMessagePhotoBlock(
                    orderNumber = orderNumber,
                    hasUpdateId = !message.updateId.isNullOrBlank(),
                    photoState = photoState,
                    onRetryPhoto = onRetryPhoto,
                    onOpenGatewaySignIn = onOpenGatewaySignIn,
                    onPreviewPhoto = onPreviewPhoto
                )
            }

            HorizontalDivider(color = BorderColor.copy(alpha = 0.65f))

            // Footer Row: Timestamp + Photo Sent indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message.formattedTimestamp,
                    color = DarkGreyText,
                    fontSize = 11.sp
                )

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (message.photoSent) {
                        GoldAccent.copy(alpha = 0.16f)
                    } else {
                        DarkSlateCard
                    },
                    border = BorderStroke(
                        1.dp,
                        if (message.photoSent) GoldAccent.copy(alpha = 0.55f) else BorderColor
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoCamera,
                            contentDescription = if (message.photoSent) "Photo sent" else "No photo sent",
                            tint = if (message.photoSent) GoldAccent else DarkGreyText,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = if (message.photoSent) "Photo Sent" else "No Photo",
                            color = if (message.photoSent) GoldAccent else DarkGreyText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SupportMessagePhotoBlock(
    orderNumber: Int,
    hasUpdateId: Boolean,
    photoState: SupportMessagePhotoState?,
    onRetryPhoto: () -> Unit,
    onOpenGatewaySignIn: () -> Unit,
    onPreviewPhoto: (ImageBitmap) -> Unit
) {
    if (!hasUpdateId) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("support_photo_unavailable_$orderNumber"),
            shape = RoundedCornerShape(10.dp),
            color = LossRed.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, LossRed.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.BrokenImage,
                    contentDescription = "Photo unavailable",
                    tint = LossRed,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Photo unavailable (missing photo ID).",
                    color = SilverGray,
                    fontSize = 12.sp
                )
            }
        }
        return
    }

    when (photoState) {
        null, is SupportMessagePhotoState.Idle, is SupportMessagePhotoState.Loading -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .testTag("support_photo_loading_$orderNumber"),
                shape = RoundedCornerShape(10.dp),
                color = DarkSlateCard,
                border = BorderStroke(1.dp, BorderColor)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        color = GoldAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Loading photo...",
                        color = SilverGray,
                        fontSize = 11.sp
                    )
                }
            }
        }
        is SupportMessagePhotoState.Loaded -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DarkSlateCard)
                    .border(1.dp, GoldAccent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .clickable { onPreviewPhoto(photoState.bitmap) }
                    .testTag("support_photo_image_$orderNumber")
            ) {
                Image(
                    bitmap = photoState.bitmap,
                    contentDescription = "Support message #$orderNumber photo attachment",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 320.dp)
                        .background(Color.Black.copy(alpha = 0.45f))
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Attached Photo",
                        color = GoldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Tap to enlarge",
                        color = DarkGreyText,
                        fontSize = 11.sp
                    )
                }
            }
        }
        is SupportMessagePhotoState.Failed -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("support_photo_unavailable_$orderNumber"),
                shape = RoundedCornerShape(10.dp),
                color = LossRed.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, LossRed.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BrokenImage,
                            contentDescription = "Photo unavailable",
                            tint = LossRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Photo Unavailable",
                                color = LossRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = photoState.message,
                                color = SilverGray,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRetryPhoto,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("support_photo_retry_$orderNumber"),
                            border = BorderStroke(1.dp, LossRed.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry Photo", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (photoState.isUnauthorized) {
                            OutlinedButton(
                                onClick = onOpenGatewaySignIn,
                                modifier = Modifier.heightIn(min = 48.dp),
                                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.65f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricBlue),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Sign In", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SupportPhotoZoomDialog(
    bitmap: ImageBitmap,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss)
                .padding(16.dp)
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = "Full-size support photo attachment",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.Center)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(DarkSlateCard.copy(alpha = 0.85f))
            ) {
                Icon(
                    imageVector = Icons.Default.Clear,
                    contentDescription = "Close photo preview",
                    tint = Color.White
                )
            }
        }
    }
}

@Composable
private fun SupportPaginationFooter(
    hasNextCursor: Boolean,
    isLoadingMore: Boolean,
    paginationError: SupportLookupError?,
    onLoadMore: () -> Unit,
    onOpenGatewaySignIn: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        paginationError?.let { err ->
            val errMsg = when (err) {
                is SupportLookupError.Unauthorized -> err.message
                is SupportLookupError.MissingTicket -> err.message
                is SupportLookupError.Unavailable -> err.message
                is SupportLookupError.Validation -> err.message
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = LossRed.copy(alpha = 0.12f)),
                border = BorderStroke(1.dp, LossRed.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = errMsg,
                        color = SilverGray,
                        fontSize = 12.sp
                    )
                    if (err is SupportLookupError.Unauthorized) {
                        TextButton(onClick = onOpenGatewaySignIn) {
                            Text("Re-authenticate Gateway Session", color = ElectricBlue, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (hasNextCursor) {
            OutlinedButton(
                onClick = onLoadMore,
                enabled = !isLoadingMore,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("support_load_more_btn"),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldAccent),
                shape = RoundedCornerShape(10.dp)
            ) {
                if (isLoadingMore) {
                    CircularProgressIndicator(
                        color = GoldAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("LOADING OLDER / NEXT PAGE...", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                } else {
                    Text("LOAD MORE MESSAGES", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun GatewayAdminKeySignInDialog(
    gatewayBaseUrl: String,
    isSigningIn: Boolean,
    signInError: String?,
    onDismiss: () -> Unit,
    onSubmitAdminKey: (String) -> Unit
) {
    var adminKeyInput by remember { mutableStateOf("") }
    var revealKey by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            adminKeyInput = ""
        }
    }

    val submitKey: () -> Unit = {
        if (!isSigningIn && adminKeyInput.isNotBlank()) {
            onSubmitAdminKey(adminKeyInput)
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isSigningIn) {
                adminKeyInput = ""
                onDismiss()
            }
        },
        containerColor = DarkSlateCard,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = ElectricBlue,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Gateway Admin Sign-In",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Sign in to ${gatewayBaseUrl.ifBlank { "the payment gateway" }} using your admin key. The server issues an HTTP-only session cookie; your admin key is never stored or logged by the app.",
                    color = SilverGray,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                OutlinedTextField(
                    value = adminKeyInput,
                    onValueChange = { adminKeyInput = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("support_admin_key_input"),
                    enabled = !isSigningIn,
                    singleLine = true,
                    label = { Text("Gateway Admin Key", fontSize = 12.sp) },
                    placeholder = { Text("Enter admin key", fontSize = 12.sp, color = DarkGreyText) },
                    visualTransformation = if (revealKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitKey() }),
                    trailingIcon = {
                        IconButton(
                            onClick = { revealKey = !revealKey },
                            enabled = !isSigningIn
                        ) {
                            Icon(
                                imageVector = if (revealKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (revealKey) "Hide admin key" else "Show admin key",
                                tint = SilverGray
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricBlue,
                        unfocusedBorderColor = BorderColor,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedLabelColor = ElectricBlue,
                        unfocusedLabelColor = SilverGray,
                        cursorColor = ElectricBlue,
                        focusedContainerColor = DeepObsidian,
                        unfocusedContainerColor = DeepObsidian
                    ),
                    shape = RoundedCornerShape(10.dp)
                )

                if (!signInError.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("support_admin_key_error"),
                        color = LossRed.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, LossRed.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = signInError,
                            color = LossRed,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = submitKey,
                enabled = !isSigningIn && adminKeyInput.isNotBlank(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("support_admin_key_submit_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricBlue,
                    contentColor = Color.White,
                    disabledContainerColor = BorderColor,
                    disabledContentColor = DarkGreyText
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("SIGNING IN...", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                } else {
                    Text("SIGN IN TO GATEWAY", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    adminKeyInput = ""
                    onDismiss()
                },
                enabled = !isSigningIn,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = SilverGray)
            }
        }
    )
}
