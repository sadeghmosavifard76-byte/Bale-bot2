package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.example.ui.components.CompactWrappingChipGroup
import com.example.ui.components.WrappingChipLabel
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.BotContact
import com.example.data.model.ContentDraft
import com.example.data.model.LeatherProduct
import com.example.data.model.formatToman
import com.example.studio.CanvasPosterGenerator
import com.example.studio.ContentPolicyGuard
import com.example.studio.PostTemplate
import com.example.studio.PostTone
import com.example.studio.PosterExportHelper
import com.example.studio.PosterSize
import com.example.studio.PosterSpec
import com.example.studio.PosterTheme
import com.example.ui.StudioImageState
import com.example.ui.StudioPostState
import com.example.ui.components.AtelierEmptyState
import com.example.ui.components.AtelierPrimaryButton
import com.example.ui.components.AtelierSectionHeader
import com.example.ui.components.AtelierTonalButton
import com.example.ui.components.HeroBanner
import com.example.ui.components.leatherStitchBorder

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContentStudioScreen(
    shopName: String,
    products: List<LeatherProduct>,
    contacts: List<BotContact>,
    drafts: List<ContentDraft>,
    postState: StudioPostState,
    imageState: StudioImageState,
    isBusy: Boolean,
    onGeneratePost: (PostTemplate, PostTone, String, LeatherProduct?) -> Unit,
    onGenerateImage: (String, String) -> Unit,
    onClearImage: () -> Unit,
    onSaveDraft: (ContentDraft) -> Unit,
    onDeleteDraft: (String) -> Unit,
    onReportAiContent: (String) -> Unit,
    onPublishToBale: (
        targetChatId: String,
        title: String,
        body: String,
        isAiGenerated: Boolean,
        isFlaggedOrReported: Boolean,
        posterBitmap: Bitmap?,
        draftId: String
    ) -> Unit
) {
    val context = LocalContext.current

    var selectedTemplate by remember { mutableStateOf(PostTemplate.PRODUCT_LAUNCH) }
    var selectedTone by remember { mutableStateOf(PostTone.LUXURY_ATELIER) }
    var selectedProductId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedProduct = remember(products, selectedProductId) {
        products.firstOrNull { it.id == selectedProductId }
    }

    var topicNotes by rememberSaveable { mutableStateOf("") }
    var editingDraftId by rememberSaveable { mutableStateOf("") }
    var postTitle by rememberSaveable { mutableStateOf("کالکشن جدید چرم طبیعی دست‌دوز") }
    var postBody by rememberSaveable { mutableStateOf("") }
    var isAiGeneratedCopy by rememberSaveable { mutableStateOf(false) }
    var isFlaggedOrReported by rememberSaveable { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }

    // Poster Canvas controls
    var posterSize by remember { mutableStateOf(PosterSize.SQUARE_1080) }
    var posterTheme by remember { mutableStateOf(PosterTheme.OBSIDIAN_GOLD) }
    var posterPriceBadge by rememberSaveable { mutableStateOf("استعلام قیمت در بله") }
    var posterFooterCta by rememberSaveable { mutableStateOf("سفارش در بله") }
    var pickedPhotoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var useAiImageInPoster by remember { mutableStateOf(false) }
    var aiImagePrompt by rememberSaveable { mutableStateOf("کیف اداری چرم گاوی طبیعی عسلی روی میز چوب گردو با نور آتلیه‌ای گرم") }
    var localExportMessage by remember { mutableStateOf<String?>(null) }

    // Publish controls
    var targetChannelOrChatId by rememberSaveable {
        mutableStateOf(contacts.firstOrNull()?.chatId.orEmpty())
    }
    var attachPosterOnPublish by rememberSaveable { mutableStateOf(true) }

    // Apply newly generated AI post text into editable editor
    LaunchedEffect(postState) {
        if (postState is StudioPostState.Ready) {
            val lines = postState.text.trim().lines().filter { it.isNotBlank() }
            if (lines.size >= 2) {
                postTitle = lines.first().removePrefix("#").trim().take(90)
                postBody = lines.drop(1).joinToString("\n").trim()
            } else {
                postBody = postState.text.trim()
            }
            isAiGeneratedCopy = postState.generatedByAi
            isFlaggedOrReported = false
        }
    }

    // Apply newly generated AI image if user wants it
    LaunchedEffect(imageState) {
        if (imageState is StudioImageState.Ready) {
            useAiImageInPoster = true
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val decoded = PosterExportHelper.decodeBitmapFromUri(context, uri)
            if (decoded != null) {
                pickedPhotoBitmap = decoded
                useAiImageInPoster = false
                localExportMessage = "عکس انتخابی با موفقیت در پیش‌نمایش پوستر قرار گرفت."
            }
        }
    }

    val activeBackgroundBitmap: Bitmap? = when {
        useAiImageInPoster && imageState is StudioImageState.Ready -> imageState.bitmap
        else -> pickedPhotoBitmap
    }
    val hasAiLabel = isAiGeneratedCopy || (useAiImageInPoster && imageState is StudioImageState.Ready)

    val posterBitmap: Bitmap = remember(
        shopName,
        postTitle,
        postBody,
        posterPriceBadge,
        posterFooterCta,
        posterSize,
        posterTheme,
        activeBackgroundBitmap,
        hasAiLabel
    ) {
        CanvasPosterGenerator.generatePosterBitmap(
            context = context,
            spec = PosterSpec(
                brandName = shopName.ifBlank { "آتلیه چرم دست‌دوز" },
                title = postTitle.ifBlank { selectedProduct?.title ?: "چرم طبیعی دست‌دوز" },
                subtitle = postBody.ifBlank { selectedProduct?.description ?: "دوخت دقیق، چرم گاوی تمام‌رخ و ضمانت اصالت" },
                priceBadge = posterPriceBadge.ifBlank {
                    selectedProduct?.let { formatToman(it.priceToman) } ?: "سفارش در بله"
                },
                footerCta = posterFooterCta,
                size = posterSize,
                theme = posterTheme,
                isAiGeneratedVisualOrCopy = hasAiLabel
            ),
            backgroundPhoto = activeBackgroundBitmap
        )
    }

    val policyCheck = remember(postTitle, postBody, isFlaggedOrReported) {
        ContentPolicyGuard.evaluateForPublish(
            title = postTitle,
            body = postBody,
            isFlaggedOrReported = isFlaggedOrReported
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("content_studio_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            HeroBanner(
                badge = "استودیو محتوا و پوسترساز بومی",
                title = "تولید پست AI، پوستر ۱۰۸۰ و انتشار امن",
                subtitle = "۷ قالب فروش × ۴ لحن، تصویرسازی هوش مصنوعی، پوسترساز Canvas روی دستگاه با خروجی بدون مجوز MediaStore و فیلتر سیاست انتشار.",
                icon = Icons.Default.MovieFilter
            )
        }

        // Section 1: AI Post Generator (7 templates x 4 tones)
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AtelierSectionHeader(
                        title = "۱. تولید پست هوشمند (۷ قالب × ۴ لحن)",
                        subtitle = "قیمت و موجودی فقط از کاتالوگ واقعی فروشگاه خوانده می‌شود."
                    )

                    Text("انتخاب قالب پست (۷ قالب):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        PostTemplate.entries.forEach { tpl ->
                            FilterChip(
                                selected = selectedTemplate == tpl,
                                onClick = { selectedTemplate = tpl },
                                label = { WrappingChipLabel(tpl.labelFa) },
                                modifier = Modifier.testTag("studio_tpl_${tpl.id}")
                            )
                        }
                    }
                    Text(
                        text = selectedTemplate.subtitleFa,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text("انتخاب لحن برند (۴ لحن):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PostTone.entries.forEach { tone ->
                            FilterChip(
                                selected = selectedTone == tone,
                                onClick = { selectedTone = tone },
                                label = { WrappingChipLabel(tone.labelFa) },
                                modifier = Modifier.testTag("studio_tone_${tone.id}")
                            )
                        }
                    }

                    if (products.isNotEmpty()) {
                        Text("اتصال به محصول کاتالوگ (اختیاری):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                            FilterChip(
                                selected = selectedProductId == null,
                                onClick = { selectedProductId = null },
                                label = { WrappingChipLabel("بدون محصول خاص") }
                            )
                            products.forEach { prod ->
                                FilterChip(
                                    selected = selectedProductId == prod.id,
                                    onClick = {
                                        selectedProductId = prod.id
                                        postTitle = prod.title
                                        posterPriceBadge = formatToman(prod.priceToman)
                                        aiImagePrompt = "${prod.title}، ${prod.leatherTypeEnum().faLabel}، رنگ ${prod.colors.ifBlank { "عسلی" }}"
                                    },
                                    label = { WrappingChipLabel(prod.title) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = topicNotes,
                        onValueChange = { topicNotes = it },
                        label = { Text("موضوع، نکته ویژه یا مناسبت پست") },
                        placeholder = { Text("مثلاً: تخفیف ارسال رایگان تا پایان هفته، چرم گاوی تبریز…") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_topic_input"),
                        minLines = 2
                    )

                    AtelierPrimaryButton(
                        text = if (postState is StudioPostState.Generating) "در حال نگارش با هوش مصنوعی…" else "تولید پست با هوش مصنوعی",
                        icon = Icons.Default.AutoAwesome,
                        enabled = postState !is StudioPostState.Generating,
                        onClick = {
                            onGeneratePost(selectedTemplate, selectedTone, topicNotes, selectedProduct)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_generate_post_btn")
                    )

                    if (postState is StudioPostState.Generating) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("در حال دریافت متن واقعی از Firebase AI Logic…", style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (postState is StudioPostState.Error) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "خطای واقعی هوش مصنوعی: ${postState.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Section 2: Editable Content + AI Disclosure Badge + Report/Policy Guard
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "۲. ویرایشگر متن و کنترل سیاست انتشار",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        if (hasAiLabel) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(99.dp),
                                modifier = Modifier.testTag("studio_ai_disclosure_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = "برچسب محتوای هوش مصنوعی",
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "تولیدشده با هوش مصنوعی",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = postTitle,
                        onValueChange = { postTitle = it },
                        label = { Text("تیتر پست و پوستر") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_post_title_input"),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = postBody,
                        onValueChange = { postBody = it },
                        label = { Text("متن پست (قابل ویرایش دستی)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_post_body_input"),
                        minLines = 4
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showReportDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("studio_report_ai_btn"),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isFlaggedOrReported) "گزارش‌شده" else "گزارش محتوای AI")
                        }
                        if (isFlaggedOrReported) {
                            AtelierTonalButton(
                                text = "اصلاح دستی انجام شد",
                                icon = Icons.Default.Edit,
                                onClick = { isFlaggedOrReported = false },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("studio_clear_flag_btn")
                            )
                        } else {
                            AtelierTonalButton(
                                text = "ذخیره پیش‌نویس",
                                icon = Icons.Default.BookmarkAdd,
                                enabled = postTitle.isNotBlank() || postBody.isNotBlank(),
                                onClick = {
                                    onSaveDraft(
                                        ContentDraft(
                                            id = editingDraftId,
                                            title = postTitle.ifBlank { "پیش‌نویس بدون عنوان" },
                                            channel = targetChannelOrChatId.ifBlank { "BALE_CHANNEL" },
                                            body = postBody,
                                            status = if (isAiGeneratedCopy) "AI_DRAFT" else "DRAFT",
                                            updatedAtEpochMs = System.currentTimeMillis()
                                        )
                                    )
                                    editingDraftId = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("studio_save_draft_btn")
                            )
                        }
                    }

                    if (!policyCheck.allowed && (postBody.isNotBlank() || isFlaggedOrReported)) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("studio_policy_blocked_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Default.ReportProblem,
                                    contentDescription = "هشدار سیاست انتشار",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "انتشار این محتوا مسدود است:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                    policyCheck.blockedReasonsFa.forEach { reason ->
                                        Text(
                                            text = "• $reason",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 3: AI Image Studio (gemini-nano-banana-2.1) + On-device Canvas Poster Generator
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AtelierSectionHeader(
                        title = "۳. پوسترساز روی دستگاه (Canvas) و تصویرسازی AI",
                        subtitle = "خروجی دقیق ۱۰۸۰×۱۰۸۰ و ۱۰۸۰×۱۳۵۰ با ۴ تم چرمی و متن فارسی RTL استاندارد"
                    )

                    Text("ابعاد پوستر:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        PosterSize.entries.forEach { sz ->
                            FilterChip(
                                selected = posterSize == sz,
                                onClick = { posterSize = sz },
                                label = { WrappingChipLabel(sz.labelFa) },
                                modifier = Modifier.testTag("poster_size_${sz.id}")
                            )
                        }
                    }

                    Text("تم رنگی پوستر (۴ تم):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                        PosterTheme.entries.forEach { th ->
                            FilterChip(
                                selected = posterTheme == th,
                                onClick = { posterTheme = th },
                                label = { WrappingChipLabel(th.labelFa) },
                                modifier = Modifier.testTag("poster_theme_${th.id}")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = posterPriceBadge,
                            onValueChange = { posterPriceBadge = it },
                            label = { Text("برچسب قیمت پوستر") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = posterFooterCta,
                            onValueChange = { posterFooterCta = it },
                            label = { Text("دعوت به اقدام") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }

                    // Background Image Controls (Photo Picker OR AI Image Gen)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("poster_pick_photo_btn"),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("عکس از گالری")
                        }
                        if (activeBackgroundBitmap != null) {
                            TextButton(
                                onClick = {
                                    pickedPhotoBitmap = null
                                    useAiImageInPoster = false
                                    onClearImage()
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("حذف تصویر پس‌زمینه")
                            }
                        }
                    }

                    HorizontalDivider()

                    Text("تصویرسازی هوش مصنوعی (بر اساس ارائه‌دهنده فعال AI):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = aiImagePrompt,
                        onValueChange = { aiImagePrompt = it },
                        label = { Text("شرح تصویر تبلیغاتی محصول چرمی") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_ai_image_prompt_input"),
                        minLines = 2
                    )
                    AtelierTonalButton(
                        text = if (imageState is StudioImageState.Generating) "در حال تصویرسازی AI (تا ۶۰ ثانیه)…" else "ساخت تصویر تبلیغاتی با AI",
                        icon = Icons.Default.Image,
                        enabled = imageState !is StudioImageState.Generating && aiImagePrompt.isNotBlank(),
                        onClick = { onGenerateImage(aiImagePrompt, "warm Persian leather atelier luxury studio lighting") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_generate_image_btn")
                    )

                    if (imageState is StudioImageState.Generating) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("در حال ساخت تصویر واقعی با مدل gemini-nano-banana-2.1…", style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (imageState is StudioImageState.Error) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "خطای تصویرسازی AI: ${imageState.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    // Live Canvas Poster Preview
                    val previewAspect = posterSize.widthPx.toFloat() / posterSize.heightPx.toFloat()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = posterBitmap.asImageBitmap(),
                            contentDescription = "پیش‌نمایش پوستر ${posterSize.labelFa}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(previewAspect)
                                .testTag("studio_poster_preview")
                        )
                    }

                    // Zero-Permission Export & Share
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AtelierPrimaryButton(
                            text = "ذخیره در گالری",
                            icon = Icons.Default.Download,
                            onClick = {
                                PosterExportHelper.exportToGalleryMediaStore(context, posterBitmap)
                                    .onSuccess { msg -> localExportMessage = msg }
                                    .onFailure { err -> localExportMessage = "خطا در ذخیره گالری: ${err.message}" }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("poster_export_mediastore_btn")
                        )
                        AtelierTonalButton(
                            text = "اشتراک‌گذاری",
                            icon = Icons.Default.Share,
                            onClick = {
                                val caption = "$postTitle\n$postBody".trim()
                                PosterExportHelper.sharePosterBitmap(context, posterBitmap, caption)
                                    .onFailure { err -> localExportMessage = "خطا در اشتراک‌گذاری: ${err.message}" }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("poster_share_intent_btn")
                        )
                    }

                    if (!localExportMessage.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = localExportMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Section 4: Publish to Bale Channel/Contact
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .leatherStitchBorder(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AtelierSectionHeader(
                        title = "۴. انتشار در کانال یا مخاطب بله",
                        subtitle = "پیش از انتشار، سیاست ایمنی و عدم وجود اطلاعات محرمانه بررسی می‌شود."
                    )

                    if (contacts.isNotEmpty()) {
                        CompactWrappingChipGroup(horizontalSpacing = 6.dp, verticalSpacing = 4.dp) {
                            contacts.forEach { contact ->
                                FilterChip(
                                    selected = targetChannelOrChatId == contact.chatId,
                                    onClick = { targetChannelOrChatId = contact.chatId },
                                    label = { WrappingChipLabel(contact.displayName) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = targetChannelOrChatId,
                        onValueChange = { targetChannelOrChatId = it },
                        label = { Text("آیدی کانال یا شناسه چت هدف (مثلاً @my_leather_channel)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_publish_target_input"),
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("ارسال همراه با تصویر پوستر ۱۰۸۰ ساخته‌شده", style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = attachPosterOnPublish,
                            onCheckedChange = { attachPosterOnPublish = it }
                        )
                    }

                    AtelierPrimaryButton(
                        text = if (attachPosterOnPublish) "انتشار پست + پوستر در بله" else "انتشار متنی در بله",
                        icon = Icons.AutoMirrored.Filled.Send,
                        enabled = !isBusy && policyCheck.allowed && targetChannelOrChatId.isNotBlank(),
                        onClick = {
                            onPublishToBale(
                                targetChannelOrChatId,
                                postTitle,
                                postBody,
                                hasAiLabel,
                                isFlaggedOrReported,
                                if (attachPosterOnPublish) posterBitmap else null,
                                editingDraftId
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_publish_bale_btn")
                    )
                }
            }
        }

        // Section 5: Saved Drafts (Room table: content_drafts)
        item {
            AtelierSectionHeader(
                title = "۵. مدیریت پیش‌نویس‌ها و پست‌های منتشرشده (${drafts.size})",
                subtitle = "ذخیره‌شده در جدول محلی content_drafts (دیتابیس Room)"
            )
        }

        if (drafts.isEmpty()) {
            item {
                AtelierEmptyState(
                    title = "هنوز پیش‌نویسی ذخیره نشده است",
                    description = "پس از تولید یا ویرایش پست در بالا، دکمه «ذخیره پیش‌نویس» را بزنید تا اینجا نگهداری شود.",
                    icon = Icons.Default.BookmarkAdd
                )
            }
        } else {
            items(drafts, key = { it.id }) { draft ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .leatherStitchBorder(cornerRadius = 18.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                                Text(draft.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val isPublished = draft.status == "PUBLISHED"
                                    Surface(
                                        color = if (isPublished) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(99.dp)
                                    ) {
                                        Text(
                                            text = when (draft.status) {
                                                "PUBLISHED" -> "منتشرشده"
                                                "AI_DRAFT" -> "پیش‌نویس AI"
                                                else -> "پیش‌نویس"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isPublished) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (draft.channel.isNotBlank()) {
                                        Text(
                                            text = draft.channel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Row {
                                IconButton(
                                    onClick = {
                                        editingDraftId = draft.id
                                        postTitle = draft.title
                                        postBody = draft.body
                                        if (draft.channel.isNotBlank() && draft.channel != "BALE_CHANNEL") {
                                            targetChannelOrChatId = draft.channel
                                        }
                                        isAiGeneratedCopy = draft.status == "AI_DRAFT"
                                        isFlaggedOrReported = false
                                    },
                                    modifier = Modifier.testTag("load_draft_${draft.id}")
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "ویرایش پیش‌نویس")
                                }
                                IconButton(
                                    onClick = { onDeleteDraft(draft.id) },
                                    modifier = Modifier.testTag("delete_draft_${draft.id}")
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "حذف پیش‌نویس",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                        if (draft.body.isNotBlank()) {
                            Text(
                                text = draft.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showReportDialog) {
        var reportReason by remember { mutableStateOf("نادرستی اطلاعات / لحن نامناسب") }
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("گزارش محتوای تولیدشده با هوش مصنوعی") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "با ثبت گزارش، انتشار این متن تا زمان ویرایش دستی و تأیید شما مسدود می‌شود.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = reportReason,
                        onValueChange = { reportReason = it },
                        label = { Text("علت گزارش") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isFlaggedOrReported = true
                        onReportAiContent(reportReason)
                        showReportDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ثبت گزارش و مسدودسازی انتشار")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReportDialog = false }) { Text("انصراف") }
            }
        )
    }
}
