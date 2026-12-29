package com.vivox.smarttidy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vivox.smarttidy.data.SmartTidyDatabase
import com.vivox.smarttidy.data.toScannedItem
import com.vivox.smarttidy.model.ScannedItem
import com.vivox.smarttidy.model.SmartCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ultra-fast Upload Picker Screen invoked when user taps "Upload File / Select Image"
 * inside Browser, ChatGPT/Claude/Antigravity Web, WeChat, etc.
 */
@Composable
fun PickerScreen(
    imagesOnly: Boolean,
    onFilePicked: (File) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var allIndexed by remember { mutableStateOf<List<ScannedItem>>(emptyList()) }
    var selectedCategory by remember { mutableStateOf<SmartCategory?>(SmartCategory.PHOTO_ID_CERT) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(imagesOnly) {
        val loaded = withContext(Dispatchers.IO) {
            SmartTidyDatabase.getInstance(context).dao().getAllCachedFiles()
                .filter { (!imagesOnly || it.isImage) && File(it.path).exists() }
                .map { it.toScannedItem() }
        }
        allIndexed = loaded
        // Default to ID Card category if non-empty, otherwise show All
        if (loaded.none { it.category == SmartCategory.PHOTO_ID_CERT }) {
            selectedCategory = null
        }
    }

    val categories = remember(imagesOnly) {
        SmartCategory.quickUploadOrdered.filter { !imagesOnly || it.isPhotoCategory }
    }

    val displayed = remember(allIndexed, selectedCategory, searchQuery) {
        val q = searchQuery.trim()
        allIndexed.filter { item ->
            val catMatch = selectedCategory == null || item.category == selectedCategory
            val qMatch = q.isEmpty() ||
                item.name.contains(q, ignoreCase = true) ||
                item.subTag.contains(q, ignoreCase = true) ||
                item.ocrSnippet.contains(q, ignoreCase = true)
            catMatch && qMatch
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "⚡ 智理 X · 秒传选择器",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "点选任意证件、票据或文档即可直接上传至当前应用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, contentDescription = "关闭")
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = {
                searchQuery = it
                if (it.isNotBlank()) selectedCategory = null
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            placeholder = { Text("搜文件名或图片里的文字（如：身份证、发票）") }
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("全部 (${allIndexed.size})") }
            )
            categories.forEach { cat ->
                val count = allIndexed.count { it.category == cat }
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text("${cat.emoji} ${cat.shortLabel} ($count)") }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider()

        if (displayed.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (allIndexed.isEmpty()) {
                        "请先打开「智理 X」执行一次一键整理建立离线索引"
                    } else {
                        "当前分类或搜索词下没有匹配项"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(displayed, key = { it.path }) { item ->
                    ScannedFileItemCard(
                        item = item,
                        actionLabel = "选中上传",
                        onShare = { onFilePicked(File(item.path)) },
                        onOpen = { onFilePicked(File(item.path)) }
                    )
                }
            }
        }
    }
}
