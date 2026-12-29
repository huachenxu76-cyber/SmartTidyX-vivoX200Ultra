package com.vivox.smarttidy

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vivox.smarttidy.dnd.FocusDndManager
import com.vivox.smarttidy.engine.DesktopFolderCategory
import com.vivox.smarttidy.engine.DesktopOrganizerEngine
import com.vivox.smarttidy.engine.InstalledAppItem
import com.vivox.smarttidy.ui.theme.SmartTidyTheme

/**
 * Translucent OriginOS Large-Folder Floating Sheet opened directly over the vivo X200 Ultra home screen
 * from pinned Smart Folders, the 4x2 Desktop Widget, or the Floating Edge Capsule!
 * Supports switching across ALL 9 smart folders, quick search, and 1-tap Focus DND toggle!
 */
class DesktopFolderPopupActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CATEGORY_NAME = "extra_desktop_category_name"
    }

    private var currentCatState = mutableStateOf(DesktopFolderCategory.SOCIAL_IM)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FocusDndManager.ensureInitialized(this)
        currentCatState.value = DesktopFolderCategory.fromNameOrDefault(
            intent?.getStringExtra(EXTRA_CATEGORY_NAME)
        )
        val engine = DesktopOrganizerEngine(this)

        setContent {
            SmartTidyTheme {
                val activeCategory by currentCatState
                FolderOverlayContent(
                    initialCategory = activeCategory,
                    onSwitchCategory = { currentCatState.value = it },
                    engine = engine,
                    onLaunch = { app ->
                        engine.launchApp(app)
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        currentCatState.value = DesktopFolderCategory.fromNameOrDefault(
            intent.getStringExtra(EXTRA_CATEGORY_NAME)
        )
    }
}

@Composable
private fun FolderOverlayContent(
    initialCategory: DesktopFolderCategory,
    onSwitchCategory: (DesktopFolderCategory) -> Unit,
    engine: DesktopOrganizerEngine,
    onLaunch: (InstalledAppItem) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val dndState by FocusDndManager.state.collectAsState()
    var allApps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var search by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        allApps = engine.scanAndClassifyDesktopApps()
    }

    val displayedApps = remember(allApps, initialCategory, search) {
        val q = search.trim()
        if (q.isNotEmpty()) {
            allApps.filter {
                it.displayLabel.contains(q, ignoreCase = true) ||
                    it.packageName.contains(q, ignoreCase = true)
            }
        } else {
            allApps.filter { it.category == initialCategory }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.50f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss
            )
            .padding(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {}
                )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${initialCategory.emoji} ${initialCategory.title} (${displayedApps.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = if (dndState.isActive) Color(0xFF7C3AED) else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clickable {
                            FocusDndManager.setFocusDndActive(context, !dndState.isActive)
                        }
                    ) {
                        Text(
                            text = if (dndState.isActive) "🌙 勿扰中" else "🌙 勿扰关",
                            color = if (dndState.isActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                }

                // Switch across all 9 Smart Folders inside one popup!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DesktopFolderCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = cat == initialCategory && search.isBlank(),
                            onClick = {
                                search = ""
                                onSwitchCategory(cat)
                            },
                            label = { Text("${cat.emoji}${cat.shortName}", maxLines = 1) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    placeholder = { Text("秒搜全机应用或分身…") },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                if (displayedApps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "暂无匹配应用",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        contentPadding = PaddingValues(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.height(320.dp)
                    ) {
                        items(displayedApps, key = { it.uniqueKey }) { app ->
                            AppGridIconTile(
                                app = app,
                                engine = engine,
                                onClick = { onLaunch(app) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppGridIconTile(
    app: InstalledAppItem,
    engine: DesktopOrganizerEngine,
    onClick: () -> Unit
) {
    val iconBitmap = remember(app.packageName) {
        engine.loadAppIconBitmap(app.packageName, 128)?.asImageBitmap()
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        Box(modifier = Modifier.size(52.dp)) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.displayLabel,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(app.category.colorHex).copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = app.category.emoji)
                }
            }
            if (app.isClone) {
                Surface(
                    color = Color(0xFF7C3AED),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    Text(
                        text = "Ⅱ分身",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = app.cleanGridLabel,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
