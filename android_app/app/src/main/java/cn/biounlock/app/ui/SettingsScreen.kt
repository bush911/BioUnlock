package cn.biounlock.app.ui

import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.biounlock.app.BuildConfig
import cn.biounlock.app.R
import cn.biounlock.app.data.AppLanguage
import cn.biounlock.app.data.PairedPcInfo
import cn.biounlock.app.data.ThemeMode

const val GITHUB_REPO_URL = "https://github.com/bush911/BioUnlock"

private val HEADING_REGEX = Regex("^\\d+\\.\\s+.*")

@Composable
fun SettingsScreen(
    res: Resources,
    themeMode: ThemeMode,
    language: AppLanguage,
    pairedPc: PairedPcInfo?,
    isBusy: Boolean,
    hostInput: String,
    portInput: String,
    onBack: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onRediscoverIp: () -> Unit,
    onHostInputChanged: (String) -> Unit,
    onPortInputChanged: (String) -> Unit,
    onSaveManualHost: (String, String) -> Unit,
    onConfirmUnpair: () -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    var showEditHost by remember { mutableStateOf(false) }
    var showUnpairConfirm by remember { mutableStateOf(false) }
    var showGuideSheet by remember { mutableStateOf(false) }
    var showDisclaimerSheet by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Top bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = res.getString(R.string.cd_back),
                    tint = cs.onBackground,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = res.getString(R.string.settings_title),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = cs.onBackground,
            )
        }

        // Appearance & Language
        SectionCard(title = res.getString(R.string.section_appearance)) {
            Text(
                text = res.getString(R.string.label_theme),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = cs.onSurfaceVariant,
            )
            M3SegmentedSelector(
                options = listOf(
                    ThemeMode.SYSTEM to res.getString(R.string.theme_system),
                    ThemeMode.LIGHT to res.getString(R.string.theme_light),
                    ThemeMode.DARK to res.getString(R.string.theme_dark),
                ),
                selected = themeMode,
                onSelected = onSelectTheme,
            )

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = res.getString(R.string.label_language),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = cs.onSurfaceVariant,
            )
            M3SegmentedSelector(
                options = listOf(
                    AppLanguage.SYSTEM to res.getString(R.string.lang_system),
                    AppLanguage.ZH to res.getString(R.string.lang_zh),
                    AppLanguage.EN to res.getString(R.string.lang_en),
                ),
                selected = language,
                onSelected = onSelectLanguage,
            )
        }

        // Device & Connection (only when paired)
        if (pairedPc != null) {
            SectionCard(title = res.getString(R.string.section_device)) {
                Text(
                    text = "${pairedPc.pcName} · ${pairedPc.host}:${pairedPc.port}",
                    fontSize = 13.sp,
                    color = cs.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onRediscoverIp,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = res.getString(R.string.btn_rediscover_ip),
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { showEditHost = !showEditHost },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = res.getString(R.string.btn_edit_ip),
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (showEditHost) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = hostInput,
                            onValueChange = onHostInputChanged,
                            label = { Text(res.getString(R.string.label_pc_ip)) },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = onPortInputChanged,
                            label = { Text(res.getString(R.string.label_port)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                onSaveManualHost(hostInput, portInput)
                                showEditHost = false
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(res.getString(R.string.action_save))
                        }
                    }
                }

                HorizontalDivider(color = cs.outlineVariant)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showUnpairConfirm = true }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = null,
                        tint = cs.error,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = res.getString(R.string.btn_unpair),
                        color = cs.error,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        // Help & Legal
        SectionCard(title = res.getString(R.string.section_help_legal)) {
            ClickableRow(
                icon = Icons.AutoMirrored.Rounded.HelpOutline,
                title = res.getString(R.string.item_quick_guide),
                onClick = { showGuideSheet = true },
            )
            HorizontalDivider(color = cs.outlineVariant)
            ClickableRow(
                icon = Icons.Rounded.Description,
                title = res.getString(R.string.item_disclaimer),
                onClick = { showDisclaimerSheet = true },
            )
        }

        // About & Open Source Badges
        SectionCard(title = res.getString(R.string.section_about)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Unified brand mark matching Adaptive Launcher Icon safe-zone proportions
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0B1412))
                        .border(1.dp, cs.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.requiredSize(78.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = res.getString(R.string.app_name),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface,
                    )
                    Text(
                        text = res.getString(R.string.about_desc),
                        fontSize = 12.sp,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            // Version pill (emerald green bg, white text) + GPL-3.0 pill (white bg, black text)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Surface(
                    color = Color(0xFF059669),
                    shape = RoundedCornerShape(50),
                ) {
                    Text(
                        text = res.getString(R.string.badge_version, BuildConfig.VERSION_NAME),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }

                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                ) {
                    Text(
                        text = res.getString(R.string.badge_license),
                        color = Color(0xFF111827),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }

            HorizontalDivider(color = cs.outlineVariant)

            ClickableRow(
                icon = Icons.Rounded.Code,
                title = res.getString(R.string.item_github),
                subtitle = if (GITHUB_REPO_URL.isNotBlank()) GITHUB_REPO_URL else res.getString(R.string.item_github_sub_pending),
                onClick = {
                    if (GITHUB_REPO_URL.isNotBlank()) {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_REPO_URL)))
                        }
                    } else {
                        Toast.makeText(
                            context,
                            res.getString(R.string.msg_github_not_published),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    if (showUnpairConfirm && pairedPc != null) {
        AlertDialog(
            onDismissRequest = { showUnpairConfirm = false },
            containerColor = cs.surfaceContainerHigh,
            titleContentColor = cs.onSurface,
            textContentColor = cs.onSurfaceVariant,
            title = { Text(res.getString(R.string.unpair_confirm_title)) },
            text = { Text(res.getString(R.string.unpair_confirm_body, pairedPc.pcName)) },
            confirmButton = {
                Button(
                    onClick = {
                        showUnpairConfirm = false
                        onConfirmUnpair()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.error,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(res.getString(R.string.unpair_confirm_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairConfirm = false }) {
                    Text(res.getString(R.string.action_cancel))
                }
            },
        )
    }

    if (showGuideSheet) {
        GuideBottomSheet(res = res, onDismiss = { showGuideSheet = false })
    }

    if (showDisclaimerSheet) {
        DisclaimerBottomSheet(res = res, onDismiss = { showDisclaimerSheet = false })
    }
}

@Composable
fun GuideBottomSheet(res: Resources, onDismiss: () -> Unit) {
    DocumentBottomSheet(
        title = res.getString(R.string.guide_title),
        body = res.getString(R.string.guide_body),
        closeLabel = res.getString(R.string.action_close),
        onDismiss = onDismiss,
    )
}

@Composable
fun DisclaimerBottomSheet(res: Resources, onDismiss: () -> Unit) {
    DocumentBottomSheet(
        title = res.getString(R.string.disclaimer_title),
        body = res.getString(R.string.disclaimer_body),
        closeLabel = res.getString(R.string.action_close),
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentBottomSheet(
    title: String,
    body: String,
    closeLabel: String,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
        contentColor = cs.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = cs.onSurface,
            )
            HorizontalDivider(color = cs.outlineVariant)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                FormattedDocumentContent(body)
            }
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(closeLabel)
                }
            }
        }
    }
}

@Composable
private fun FormattedDocumentContent(text: String) {
    val cs = MaterialTheme.colorScheme
    val lines = remember(text) { text.split('\n') }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (rawLine in lines) {
            val line = rawLine.trimEnd()
            when {
                line.isBlank() -> {
                    Spacer(modifier = Modifier.height(6.dp))
                }
                HEADING_REGEX.matches(line) -> {
                    Text(
                        text = line,
                        color = cs.primary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 20.sp,
                    )
                }
                line.startsWith("• ") || line.startsWith("· ") -> {
                    val content = line.drop(2)
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "•",
                            color = cs.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 20.sp,
                            modifier = Modifier.width(16.dp),
                        )
                        Text(
                            text = content,
                            color = cs.onSurface,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                else -> {
                    Text(
                        text = line,
                        color = cs.onSurface,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                color = cs.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> M3SegmentedSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelected: (T) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, label) ->
            val isSelected = value == selected
            SegmentedButton(
                selected = isSelected,
                onClick = { onSelected(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = { SegmentedButtonDefaults.Icon(active = isSelected) },
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = cs.primaryContainer,
                    activeContentColor = cs.onPrimaryContainer,
                    activeBorderColor = cs.primary,
                    inactiveContainerColor = cs.surface,
                    inactiveContentColor = cs.onSurface,
                    inactiveBorderColor = cs.outline,
                ),
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ClickableRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = cs.primary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = cs.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = cs.onSurfaceVariant,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
