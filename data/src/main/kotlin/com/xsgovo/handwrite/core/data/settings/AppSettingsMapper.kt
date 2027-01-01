package com.xsgovo.handwrite.core.data.settings

import com.xsgovo.handwrite.core.model.AppSettings
import com.xsgovo.handwrite.core.model.BackBehavior
import com.xsgovo.handwrite.core.model.BrushId
import com.xsgovo.handwrite.core.model.CompressionQuality
import com.xsgovo.handwrite.core.model.DocumentId
import com.xsgovo.handwrite.core.model.ExportResolution
import com.xsgovo.handwrite.core.model.ImageFormat
import com.xsgovo.handwrite.core.model.InputMode
import com.xsgovo.handwrite.core.model.NoteLayout
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.PageTemplate
import com.xsgovo.handwrite.core.model.PatternType
import com.xsgovo.handwrite.core.model.PressureSensitivity
import com.xsgovo.handwrite.core.model.SideButtonAction
import com.xsgovo.handwrite.core.model.StartupTarget
import com.xsgovo.handwrite.core.model.ThemeMode

internal fun AppSettingsPayload.toDomain(): AppSettings {
    val defaults = AppSettings()
    val colors = colorSlotsList.takeIf { it.isNotEmpty() } ?: defaults.colorSlots
    val activeSlot = activeColorSlot.coerceIn(colors.indices)
    val widths = widthStepsList
        .takeIf { it.size == defaults.widthSteps.size }
        ?.map { it.coerceIn(1, 100) }
        ?: defaults.widthSteps
    val activeWidth = if (hasActiveWidthSlot()) {
        activeWidthSlot.coerceIn(widths.indices)
    } else {
        defaults.activeWidthSlot
    }
    val candidates = pickerCandidatesList
        .takeIf { it.isNotEmpty() && it.size <= defaults.pickerCandidates.size }
        ?: defaults.pickerCandidates
    return AppSettings(
        inputMode = if (inputMode == com.xsgovo.handwrite.core.data.settings.InputMode.INPUT_MODE_STYLUS) InputMode.STYLUS else InputMode.FINGER,
        themeMode = when (themeMode) {
            com.xsgovo.handwrite.core.data.settings.ThemeMode.THEME_MODE_LIGHT -> ThemeMode.LIGHT
            com.xsgovo.handwrite.core.data.settings.ThemeMode.THEME_MODE_DARK -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        },
        dynamicColor = if (hasDynamicColor()) dynamicColor else defaults.dynamicColor,
        // 新安装的 Serializer 默认值显式写入 false。旧设置没有此字段，升级时跳过欢迎页。
        hasCompletedOnboarding = !hasOnboardingCompleted() || onboardingCompleted,
        lastOpenedDocumentId = lastOpenedDocumentId.takeIf { it > 0 }?.let(::DocumentId),
        startupTarget = when (startupTarget) {
            StartupTargetSetting.STARTUP_TARGET_LIBRARY -> StartupTarget.LIBRARY
            StartupTargetSetting.STARTUP_TARGET_BLANK_CANVAS -> StartupTarget.BLANK_CANVAS
            else -> StartupTarget.LAST_DOCUMENT
        },
        imageFormat = when (imageFormat) {
            com.xsgovo.handwrite.core.data.settings.ImageFormat.IMAGE_FORMAT_PNG -> ImageFormat.PNG
            com.xsgovo.handwrite.core.data.settings.ImageFormat.IMAGE_FORMAT_WEBP -> ImageFormat.WEBP
            com.xsgovo.handwrite.core.data.settings.ImageFormat.IMAGE_FORMAT_JPEG -> ImageFormat.JPEG
            else -> ImageFormat.AUTO
        },
        exportResolution = when (exportResolution) {
            com.xsgovo.handwrite.core.data.settings.ExportResolution.EXPORT_RESOLUTION_SMALL -> ExportResolution.SMALL
            com.xsgovo.handwrite.core.data.settings.ExportResolution.EXPORT_RESOLUTION_HIGH -> ExportResolution.HIGH
            else -> ExportResolution.STANDARD
        },
        compressionQuality = when (compressionQuality) {
            com.xsgovo.handwrite.core.data.settings.CompressionQuality.COMPRESSION_QUALITY_LOW -> CompressionQuality.LOW
            com.xsgovo.handwrite.core.data.settings.CompressionQuality.COMPRESSION_QUALITY_HIGH -> CompressionQuality.HIGH
            else -> CompressionQuality.BALANCED
        },
        backBehavior = if (backBehavior == com.xsgovo.handwrite.core.data.settings.BackBehavior.BACK_BEHAVIOR_OPEN_LIBRARY) BackBehavior.OPEN_LIBRARY else BackBehavior.EXIT_APP,
        sideButtonAction = when (sideButtonAction) {
            com.xsgovo.handwrite.core.data.settings.SideButtonAction.SIDE_BUTTON_ACTION_TOGGLE_ERASER -> SideButtonAction.TOGGLE_ERASER
            com.xsgovo.handwrite.core.data.settings.SideButtonAction.SIDE_BUTTON_ACTION_UNDO -> SideButtonAction.UNDO
            else -> SideButtonAction.TEMPORARY_ERASER
        },
        pressureSensitivity = when (pressureSensitivity) {
            PressureSensitivitySetting.PRESSURE_SETTING_LOW -> PressureSensitivity.LOW
            PressureSensitivitySetting.PRESSURE_SETTING_HIGH -> PressureSensitivity.HIGH
            PressureSensitivitySetting.PRESSURE_SETTING_OFF -> PressureSensitivity.OFF
            else -> PressureSensitivity.STANDARD
        },
        activeBrushId = BrushId(activeBrushId.ifBlank { defaults.activeBrushId.value }),
        colorSlots = colors,
        activeColorSlot = activeSlot,
        pickerCandidates = candidates,
        widthSteps = widths,
        activeWidthSlot = activeWidth,
        defaultNoteLayout = when (defaultNoteLayout) {
            NoteLayoutSetting.NOTE_LAYOUT_VERTICAL -> NoteLayout.VERTICAL
            NoteLayoutSetting.NOTE_LAYOUT_INFINITE -> NoteLayout.INFINITE
            else -> defaults.defaultNoteLayout
        },
        defaultPageTemplate = when (defaultPageTemplate) {
            PageTemplateSetting.PAGE_TEMPLATE_THREE_BY_FOUR -> PageTemplate.THREE_BY_FOUR
            PageTemplateSetting.PAGE_TEMPLATE_FOUR_BY_THREE -> PageTemplate.FOUR_BY_THREE
            PageTemplateSetting.PAGE_TEMPLATE_SQUARE -> PageTemplate.SQUARE
            PageTemplateSetting.PAGE_TEMPLATE_NINE_BY_SIXTEEN -> PageTemplate.NINE_BY_SIXTEEN
            else -> PageTemplate.LEGACY_PORTRAIT
        },
        defaultBackground = if (hasDefaultBackgroundColor() || hasDefaultBackgroundStyle()) {
            backgroundFromColorAndStyle()
        } else {
            // 历史载荷只有整块背景枚举；新字段缺席时按旧枚举回读。
            when (defaultBackground) {
                DefaultBackgroundSetting.DEFAULT_BACKGROUND_TRANSPARENT -> PageBackground.Transparent
                DefaultBackgroundSetting.DEFAULT_BACKGROUND_LINED -> PageBackground.Pattern(PatternType.LINED)
                DefaultBackgroundSetting.DEFAULT_BACKGROUND_GRID -> PageBackground.Pattern(PatternType.GRID)
                else -> PageBackground.Solid()
            }
        },
    )
}

// 底色与样式自由组合：透明底 + 样式时，样式线条画在透明底上。
private fun AppSettingsPayload.backgroundFromColorAndStyle(): PageBackground {
    val colorArgb = when (defaultBackgroundColor) {
        com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_GRAY -> PageBackground.GRAY
        com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_CREAM -> PageBackground.CREAM
        com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_PINK -> PageBackground.PINK
        com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_TEAL -> PageBackground.TEAL
        com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_TRANSPARENT -> PageBackground.TRANSPARENT
        com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_BLACK -> PageBackground.BLACK
        else -> PageBackground.WHITE
    }
    return when (defaultBackgroundStyle) {
        com.xsgovo.handwrite.core.data.settings.DefaultBackgroundStyleSetting.BACKGROUND_STYLE_LINED ->
            PageBackground.Pattern(PatternType.LINED, colorArgb)
        com.xsgovo.handwrite.core.data.settings.DefaultBackgroundStyleSetting.BACKGROUND_STYLE_GRID ->
            PageBackground.Pattern(PatternType.GRID, colorArgb)
        else -> if (colorArgb == PageBackground.TRANSPARENT) PageBackground.Transparent else PageBackground.Solid(colorArgb)
    }
}

internal fun AppSettings.toProto(): AppSettingsPayload = AppSettingsPayload.newBuilder()
    .setInputMode(if (inputMode == InputMode.STYLUS) com.xsgovo.handwrite.core.data.settings.InputMode.INPUT_MODE_STYLUS else com.xsgovo.handwrite.core.data.settings.InputMode.INPUT_MODE_FINGER)
    .setThemeMode(
        when (themeMode) {
            ThemeMode.SYSTEM -> com.xsgovo.handwrite.core.data.settings.ThemeMode.THEME_MODE_SYSTEM
            ThemeMode.LIGHT -> com.xsgovo.handwrite.core.data.settings.ThemeMode.THEME_MODE_LIGHT
            ThemeMode.DARK -> com.xsgovo.handwrite.core.data.settings.ThemeMode.THEME_MODE_DARK
        },
    )
    .setDynamicColor(dynamicColor)
    .setImageFormat(
        when (imageFormat) {
            ImageFormat.AUTO -> com.xsgovo.handwrite.core.data.settings.ImageFormat.IMAGE_FORMAT_AUTO
            ImageFormat.PNG -> com.xsgovo.handwrite.core.data.settings.ImageFormat.IMAGE_FORMAT_PNG
            ImageFormat.WEBP -> com.xsgovo.handwrite.core.data.settings.ImageFormat.IMAGE_FORMAT_WEBP
            ImageFormat.JPEG -> com.xsgovo.handwrite.core.data.settings.ImageFormat.IMAGE_FORMAT_JPEG
        },
    )
    .setExportResolution(
        when (exportResolution) {
            ExportResolution.SMALL -> com.xsgovo.handwrite.core.data.settings.ExportResolution.EXPORT_RESOLUTION_SMALL
            ExportResolution.STANDARD -> com.xsgovo.handwrite.core.data.settings.ExportResolution.EXPORT_RESOLUTION_STANDARD
            ExportResolution.HIGH -> com.xsgovo.handwrite.core.data.settings.ExportResolution.EXPORT_RESOLUTION_HIGH
        },
    )
    .setCompressionQuality(
        when (compressionQuality) {
            CompressionQuality.LOW -> com.xsgovo.handwrite.core.data.settings.CompressionQuality.COMPRESSION_QUALITY_LOW
            CompressionQuality.BALANCED -> com.xsgovo.handwrite.core.data.settings.CompressionQuality.COMPRESSION_QUALITY_BALANCED
            CompressionQuality.HIGH -> com.xsgovo.handwrite.core.data.settings.CompressionQuality.COMPRESSION_QUALITY_HIGH
        },
    )
    .setBackBehavior(if (backBehavior == BackBehavior.OPEN_LIBRARY) com.xsgovo.handwrite.core.data.settings.BackBehavior.BACK_BEHAVIOR_OPEN_LIBRARY else com.xsgovo.handwrite.core.data.settings.BackBehavior.BACK_BEHAVIOR_EXIT_APP)
    .setSideButtonAction(
        when (sideButtonAction) {
            SideButtonAction.TEMPORARY_ERASER -> com.xsgovo.handwrite.core.data.settings.SideButtonAction.SIDE_BUTTON_ACTION_TEMPORARY_ERASER
            SideButtonAction.TOGGLE_ERASER -> com.xsgovo.handwrite.core.data.settings.SideButtonAction.SIDE_BUTTON_ACTION_TOGGLE_ERASER
            SideButtonAction.UNDO -> com.xsgovo.handwrite.core.data.settings.SideButtonAction.SIDE_BUTTON_ACTION_UNDO
        },
    )
    .setPressureSensitivity(
        when (pressureSensitivity) {
            PressureSensitivity.LOW -> PressureSensitivitySetting.PRESSURE_SETTING_LOW
            PressureSensitivity.STANDARD -> PressureSensitivitySetting.PRESSURE_SETTING_STANDARD
            PressureSensitivity.HIGH -> PressureSensitivitySetting.PRESSURE_SETTING_HIGH
            PressureSensitivity.OFF -> PressureSensitivitySetting.PRESSURE_SETTING_OFF
        },
    )
    .setActiveBrushId(activeBrushId.value)
    .addAllColorSlots(colorSlots)
    .setActiveColorSlot(activeColorSlot)
    .addAllPickerCandidates(pickerCandidates)
    .addAllWidthSteps(widthSteps)
    .setActiveWidthSlot(activeWidthSlot)
    .setOnboardingCompleted(hasCompletedOnboarding)
    .apply { this@toProto.lastOpenedDocumentId?.let { setLastOpenedDocumentId(it.value) } }
    .setStartupTarget(
        when (startupTarget) {
            StartupTarget.LAST_DOCUMENT -> StartupTargetSetting.STARTUP_TARGET_LAST_DOCUMENT
            StartupTarget.LIBRARY -> StartupTargetSetting.STARTUP_TARGET_LIBRARY
            StartupTarget.BLANK_CANVAS -> StartupTargetSetting.STARTUP_TARGET_BLANK_CANVAS
        },
    )
    .setDefaultNoteLayout(
        when (defaultNoteLayout) {
            NoteLayout.HORIZONTAL -> NoteLayoutSetting.NOTE_LAYOUT_HORIZONTAL
            NoteLayout.VERTICAL -> NoteLayoutSetting.NOTE_LAYOUT_VERTICAL
            NoteLayout.INFINITE -> NoteLayoutSetting.NOTE_LAYOUT_INFINITE
        },
    )
    .setDefaultPageTemplate(
        when (defaultPageTemplate) {
            PageTemplate.LEGACY_PORTRAIT -> PageTemplateSetting.PAGE_TEMPLATE_LEGACY_PORTRAIT
            PageTemplate.THREE_BY_FOUR -> PageTemplateSetting.PAGE_TEMPLATE_THREE_BY_FOUR
            PageTemplate.FOUR_BY_THREE -> PageTemplateSetting.PAGE_TEMPLATE_FOUR_BY_THREE
            PageTemplate.SQUARE -> PageTemplateSetting.PAGE_TEMPLATE_SQUARE
            PageTemplate.NINE_BY_SIXTEEN -> PageTemplateSetting.PAGE_TEMPLATE_NINE_BY_SIXTEEN
        },
    )
    .setDefaultBackgroundColor(defaultBackground.backgroundColorSetting())
    .setDefaultBackgroundStyle(defaultBackground.backgroundStyleSetting())
    .build()

// 底色枚举只覆盖内置预设；未知 argb 按白色处理（历史页面背景保存在页面载荷里，不受影响）。
private fun PageBackground.backgroundColorSetting(): com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting {
    val argb = when (this) {
        is PageBackground.Solid -> argb
        PageBackground.Transparent -> PageBackground.TRANSPARENT
        is PageBackground.Pattern -> baseArgb
        else -> PageBackground.WHITE
    }
    return when (argb) {
        PageBackground.GRAY -> com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_GRAY
        PageBackground.CREAM -> com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_CREAM
        PageBackground.PINK -> com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_PINK
        PageBackground.TEAL -> com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_TEAL
        PageBackground.TRANSPARENT -> com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_TRANSPARENT
        PageBackground.BLACK -> com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_BLACK
        else -> com.xsgovo.handwrite.core.data.settings.DefaultBackgroundColorSetting.BACKGROUND_COLOR_WHITE
    }
}

private fun PageBackground.backgroundStyleSetting(): com.xsgovo.handwrite.core.data.settings.DefaultBackgroundStyleSetting =
    when (this) {
        is PageBackground.Pattern ->
            if (type == PatternType.GRID) {
                com.xsgovo.handwrite.core.data.settings.DefaultBackgroundStyleSetting.BACKGROUND_STYLE_GRID
            } else {
                com.xsgovo.handwrite.core.data.settings.DefaultBackgroundStyleSetting.BACKGROUND_STYLE_LINED
            }
        else -> com.xsgovo.handwrite.core.data.settings.DefaultBackgroundStyleSetting.BACKGROUND_STYLE_NONE
    }
