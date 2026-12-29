package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.BankCategory
import com.example.data.NigerianBank
import com.example.data.NigerianBankData
import com.example.ui.theme.*

@Composable
fun NigerianBankPickerDialog(
    selectedBankName: String,
    onBankSelected: (String) -> Unit,
    onDismissRequest: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategoryFilter by remember { mutableStateOf<BankCategory?>(null) }

    val allBanks = remember { NigerianBankData.banks }

    val filteredBanks = remember(searchQuery, selectedCategoryFilter) {
        allBanks.filter { bank ->
            val matchesCategory = selectedCategoryFilter == null || bank.category == selectedCategoryFilter
            val matchesSearch = searchQuery.isBlank() || 
                bank.name.contains(searchQuery.trim(), ignoreCase = true) ||
                bank.code.contains(searchQuery.trim())
            matchesCategory && matchesSearch
        }
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.85f),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DeepObsidian),
            border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(GoldAccent.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Home,
                                contentDescription = null,
                                tint = GoldAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "SELECT NIGERIAN BANK / FINTECH",
                                color = GoldAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.5.sp
                            )
                            Text(
                                text = "45+ Verified Commercial Banks & Fintechs",
                                color = SilverGray,
                                fontSize = 9.sp
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismissRequest,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = DarkGreyText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(color = BorderColor)

                // Search Bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { 
                        Text("Search e.g. OPay, PalmPay, Kuda, GTB, Zenith...", fontSize = 11.sp, color = DarkGreyText) 
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = DarkGreyText, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = DarkSlateCard,
                        unfocusedContainerColor = DarkSlateCard,
                        focusedBorderColor = GoldAccent,
                        unfocusedBorderColor = BorderColor
                    )
                )

                // Category Filter Chips
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedCategoryFilter == null,
                            onClick = { selectedCategoryFilter = null },
                            label = { Text("All (${allBanks.size})", fontSize = 10.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldAccent,
                                selectedLabelColor = DeepObsidian,
                                containerColor = DarkSlateCard,
                                labelColor = SilverGray
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = selectedCategoryFilter == BankCategory.FINTECH,
                            onClick = { 
                                selectedCategoryFilter = if (selectedCategoryFilter == BankCategory.FINTECH) null else BankCategory.FINTECH 
                            },
                            label = { Text("Fintech / Neo-Banks", fontSize = 10.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldGreen,
                                selectedLabelColor = DeepObsidian,
                                containerColor = DarkSlateCard,
                                labelColor = SilverGray
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = selectedCategoryFilter == BankCategory.COMMERCIAL,
                            onClick = { 
                                selectedCategoryFilter = if (selectedCategoryFilter == BankCategory.COMMERCIAL) null else BankCategory.COMMERCIAL 
                            },
                            label = { Text("Commercial Banks", fontSize = 10.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricBlue,
                                selectedLabelColor = DeepObsidian,
                                containerColor = DarkSlateCard,
                                labelColor = SilverGray
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = selectedCategoryFilter == BankCategory.MICROFINANCE,
                            onClick = { 
                                selectedCategoryFilter = if (selectedCategoryFilter == BankCategory.MICROFINANCE) null else BankCategory.MICROFINANCE 
                            },
                            label = { Text("Microfinance Banks", fontSize = 10.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GoldAccent.copy(alpha = 0.8f),
                                selectedLabelColor = DeepObsidian,
                                containerColor = DarkSlateCard,
                                labelColor = SilverGray
                            )
                        )
                    }
                }

                // Bank List
                if (filteredBanks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, tint = DarkGreyText, modifier = Modifier.size(36.dp))
                            Text("No bank found matching '$searchQuery'", color = SilverGray, fontSize = 11.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredBanks) { bank ->
                            val isSelected = bank.name.equals(selectedBankName, ignoreCase = true)
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        onBankSelected(bank.name)
                                        onDismissRequest()
                                    },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) GoldAccent.copy(alpha = 0.15f) else DarkSlateCard
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) GoldAccent else BorderColor.copy(alpha = 0.5f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        // Category Indicator Dot or Avatar
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when (bank.category) {
                                                        BankCategory.FINTECH -> EmeraldGreen.copy(alpha = 0.2f)
                                                        BankCategory.COMMERCIAL -> ElectricBlue.copy(alpha = 0.2f)
                                                        else -> GoldAccent.copy(alpha = 0.2f)
                                                    }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = bank.name.firstOrNull()?.toString() ?: "B",
                                                color = when (bank.category) {
                                                    BankCategory.FINTECH -> EmeraldGreen
                                                    BankCategory.COMMERCIAL -> ElectricBlue
                                                    else -> GoldAccent
                                                },
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }

                                        Column {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = bank.name,
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold
                                                )
                                                if (bank.isPopular) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(GoldAccent.copy(alpha = 0.2f))
                                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                                    ) {
                                                        Text("POPULAR", color = GoldAccent, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                            Text(
                                                text = bank.category.label,
                                                color = when (bank.category) {
                                                    BankCategory.FINTECH -> EmeraldGreen
                                                    BankCategory.COMMERCIAL -> ElectricBlue
                                                    else -> SilverGray
                                                },
                                                fontSize = 9.sp
                                            )
                                        }
                                    }

                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = GoldAccent,
                                            modifier = Modifier.size(18.dp)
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
}
