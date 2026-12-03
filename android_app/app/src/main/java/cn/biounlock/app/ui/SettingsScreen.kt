package cn.biounlock.app.ui

import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.biounlock.app.BuildConfig
import cn.biounlock.app.R
import cn.biounlock.app.data.AppLanguage
import cn.biounlock.app.data.PairedPcInfo
import cn.biounlock.app.data.ThemeColor
import cn.biounlock.app.data.ThemeMode

const val GITHUB_REPO_URL = "https://github.com/bush911/BioUnlock"

private val HEADING_REGEX = Regex("^\\d+\\.\\s+.*")

@Composable
fun ToolsScreen(
    res: Resources,
    themeMode: ThemeMode,
    themeColor: ThemeColor,
    language: AppLanguage,
    autoPromptBiometric: Boolean,
    pairedPc: PairedPcInfo?,
    isBusy: Boolean,
    hostInput: String,
    portInput: String,
    onBack: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectThemeColor: (ThemeColor) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onToggleAutoPrompt: (Boolean) -> Unit,
    onRediscoverIp: () -> Unit,
    onHostInputChanged: (String) -> Unit,
    onPortInputChanged: (String) -> Unit,
    onSaveManualHost: (String, String) -> Unit,
    onConfirmUnpair: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val palette = LocalBioPalette.current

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
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        ExpressiveTopBar(
            title = res.getString(R.string.settings_title),
            backCd = res.getString(R.string.cd_back),
            onBack = onBack,
        )

        // Group 1: Pairing (shown when paired)
        if (pairedPc != null) {
            Column {
                GroupLabel(res.getString(R.string.section_pairing))
                ExpressiveGroupCard {
                    ExpressiveRow(
                        icon = Icons.Rounded.Computer,
                        title = pairedPc.pcName,
                        subtitle = "${pairedPc.host}:${pairedPc.port}",
                        iconTint = cs.primary,
                        trailing = {},
                        onClick = null,
                    )
                    ExpressiveDivider()
                    ExpressiveRow(
                        icon = Icons.Rounded.Search,
                        title = res.getString(R.string.btn_rediscover_ip),
                        enabled = !isBusy,
                        onClick = onRediscoverIp,
                    )
                    ExpressiveDivider()
                    ExpressiveRow(
                        icon = Icons.Rounded.Edit,
                        title = res.getString(R.string.btn_edit_ip),
                        onClick = { showEditHost = true },
                    )
                    ExpressiveDivider()
                    ExpressiveRow(
                        icon = Icons.Rounded.LinkOff,
                        title = res.getString(R.string.btn_unpair),
                        iconTint = cs.error,
                        iconBg = cs.errorContainer.copy(alpha = 0.65f),
                        titleColor = cs.error,
                        trailing = {},
                        onClick = { showUnpairConfirm = true },
                    )
                }
            }
        }

        // Group 2: Settings (Theme Mode, Accent Color, Language, Auto-Prompt)
        Column {
            GroupLabel(res.getString(R.string.section_settings))
            ExpressiveGroupCard {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    SelectorHeader(
                        icon = Icons.Rounded.LightMode,
                        label = res.getString(R.string.label_theme),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CapsuleTileSelector(
                        options = listOf(
                            Triple(ThemeMode.SYSTEM, Icons.Rounded.BrightnessAuto, res.getString(R.string.theme_system)),
                            Triple(ThemeMode.LIGHT, Icons.Rounded.LightMode, res.getString(R.string.theme_light)),
                            Triple(ThemeMode.DARK, Icons.Rounded.DarkMode, res.getString(R.string.theme_dark)),
                        ),
                        selected = themeMode,
                        onSelected = onSelectTheme,
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.6.dp,
                    color = cs.outlineVariant,
                )

                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    SelectorHeader(
                        icon = Icons.Rounded.Palette,
                        label = res.getString(R.string.label_theme_color),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Arrangement.SpaceBetween
                        } else {
                            Arrangement.spacedBy(10.dp)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            ColorSwatchDot(
                                color = if (themeColor == ThemeColor.DYNAMIC) cs.primary else Color(0xFF0EA5E9),
                                isSelected = themeColor == ThemeColor.DYNAMIC,
                                isDynamic = true,
                                contentDescription = res.getString(R.string.color_dynamic),
                                onClick = { onSelectThemeColor(ThemeColor.DYNAMIC) },
                            )
                        }
                        for (spec in PRESET_ACCENTS) {
                            ColorSwatchDot(
                                color = spec.swatchColor,
                                isSelected = themeColor == spec.themeColor,
                                isDynamic = false,
                                contentDescription = spec.themeColor.key,
                                onClick = { onSelectThemeColor(spec.themeColor) },
                            )
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.6.dp,
                    color = cs.outlineVariant,
                )

                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    SelectorHeader(
                        icon = Icons.Rounded.Language,
                        label = res.getString(R.string.label_language),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    CapsuleTileSelector(
                        options = listOf(
                            Triple(AppLanguage.SYSTEM, null, res.getString(R.string.lang_system)),
                            Triple(AppLanguage.ZH, null, res.getString(R.string.lang_zh)),
                            Triple(AppLanguage.EN, null, res.getString(R.string.lang_en)),
                        ),
                        selected = language,
                        onSelected = onSelectLanguage,
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.6.dp,
                    color = cs.outlineVariant,
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleAutoPrompt(!autoPromptBiometric) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.iconCircleBg),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = res.getString(R.string.toggle_auto_prompt_title),
                            color = cs.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = res.getString(R.string.toggle_auto_prompt_desc),
                            color = cs.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = autoPromptBiometric,
                        onCheckedChange = onToggleAutoPrompt,
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = cs.primary,
                            checkedThumbColor = Color.White,
                        ),
                    )
                }
            }
        }

        // Group 3: Other (Guide, Disclaimer, About)
        Column {
            GroupLabel(res.getString(R.string.section_other))
            ExpressiveGroupCard {
                ExpressiveRow(
                    icon = Icons.AutoMirrored.Rounded.HelpOutline,
                    title = res.getString(R.string.item_quick_guide),
                    onClick = { showGuideSheet = true },
                )
                ExpressiveDivider()
                ExpressiveRow(
                    icon = Icons.Rounded.Description,
                    title = res.getString(R.string.item_disclaimer),
                    onClick = { showDisclaimerSheet = true },
                )
                ExpressiveDivider()
                ExpressiveRow(
                    icon = Icons.Rounded.Info,
                    title = res.getString(R.string.about_title),
                    onClick = onOpenAbout,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
    }

    if (showEditHost) {
        AlertDialog(
            onDismissRequest = { showEditHost = false },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(24.dp),
            title = { Text(res.getString(R.string.edit_ip_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = hostInput,
                        onValueChange = onHostInputChanged,
                        label = { Text(res.getString(R.string.label_pc_ip)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = portInput,
                        onValueChange = onPortInputChanged,
                        label = { Text(res.getString(R.string.label_port)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveManualHost(hostInput, portInput)
                        showEditHost = false
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(res.getString(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditHost = false }) {
                    Text(res.getString(R.string.action_cancel))
                }
            },
        )
    }

    if (showUnpairConfirm && pairedPc != null) {
        AlertDialog(
            onDismissRequest = { showUnpairConfirm = false },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(24.dp),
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
                    shape = RoundedCornerShape(12.dp),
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
fun AboutScreen(
    res: Resources,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        ExpressiveTopBar(
            title = res.getString(R.string.about_title),
            backCd = res.getString(R.string.cd_back),
            onBack = onBack,
        )

        // Centered Hero (FlClash About style without update clutter)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 6.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF0B1412))
                    .border(1.dp, cs.primary.copy(alpha = 0.45f), RoundedCornerShape(22.dp)),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.requiredSize(108.dp),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = res.getString(R.string.app_name),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = cs.onBackground,
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = cs.primary,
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
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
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

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = res.getString(R.string.about_full_desc),
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        Column {
            GroupLabel(res.getString(R.string.section_more))
            ExpressiveGroupCard {
                ExpressiveRow(
                    icon = Icons.Rounded.Code,
                    title = res.getString(R.string.item_project),
                    subtitle = if (GITHUB_REPO_URL.isNotBlank()) {
                        res.getString(R.string.item_project_url)
                    } else {
                        res.getString(R.string.item_github_sub_pending)
                    },
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    },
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
        }
    }
}

@Composable
private fun ExpressiveTopBar(
    title: String,
    backCd: String,
    onBack: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
    ) {
        Surface(
            color = cs.surfaceContainer,
            shape = CircleShape,
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = backCd,
                    tint = cs.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold,
            color = cs.onBackground,
        )
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 10.dp, bottom = 7.dp),
    )
}

@Composable
private fun ExpressiveGroupCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun ExpressiveDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun ExpressiveRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconBg: Color = LocalBioPalette.current.iconCircleBg,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    },
    onClick: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(enabled = enabled, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(iconBg),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(19.dp),
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = titleColor,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = cs.onSurfaceVariant,
                )
            }
        }
        trailing()
    }
}

@Composable
private fun SelectorHeader(icon: ImageVector, label: String) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = cs.onSurface,
        )
    }
}

@Composable
private fun <T> CapsuleTileSelector(
    options: List<Triple<T, ImageVector?, String>>,
    selected: T,
    onSelected: (T) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        for ((value, icon, label) in options) {
            val isSelected = value == selected
            val bg = if (isSelected) cs.primary else cs.surfaceContainerHigh
            val fg = if (isSelected) Color.White else cs.onSurface
            Surface(
                color = bg,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onSelected(value) },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 6.dp),
                ) {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = fg,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                    }
                    Text(
                        text = label,
                        color = fg,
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
}

@Composable
private fun ColorSwatchDot(
    color: Color,
    isSelected: Boolean,
    isDynamic: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val checkTint = if (color.luminance() > 0.6f) Color(0xFF111827) else Color.White
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        if (isSelected) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .border(2.dp, color, CircleShape)
                    .padding(3.5.dp)
                    .clip(CircleShape)
                    .background(color),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = contentDescription,
                    tint = checkTint,
                    modifier = Modifier.size(15.dp),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
        if (isDynamic) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(15.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Colorize,
                        contentDescription = contentDescription,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(9.dp),
                    )
                }
            }
        }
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
        containerColor = cs.surfaceContainer,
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
                    shape = RoundedCornerShape(12.dp),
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
