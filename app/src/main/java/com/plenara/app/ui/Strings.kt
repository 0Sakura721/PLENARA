package com.plenara.app.ui

/**
 * Chrome-string i18n (v0.19.0 COGNARA branch): tabs, settings
 * categories, common actions and home/feed/goals headers in Chinese
 * and English, selected by AppPreferences.language ("zh" | "en").
 *
 * Honest scope: this covers the app chrome only. Body copy inside
 * individual settings sections, cards and dialogs is still Chinese;
 * model replies follow the selected language via SystemPrompt.
 * Both locales share one data class, so a missing translation is a
 * compile error, not a runtime blank (see StringsTest).
 */
data class AppStrings(
    val appName: String,
    // Five tabs (bottom bar order is fixed: cabin/courses/ask/review/mine).
    val tabCabin: String,
    val tabCourses: String,
    val tabAsk: String,
    val tabReview: String,
    val tabMine: String,
    // Common actions.
    val save: String,
    val cancel: String,
    val delete: String,
    val back: String,
    val settings: String,
    val edit: String,
    val add: String,
    val create: String,
    val close: String,
    val confirm: String,
    val retry: String,
    val searchSettings: String,
    // Settings categories.
    val catModel: String,
    val catLearn: String,
    val catAppearance: String,
    val catData: String,
    val catAbout: String,
    // Home headers.
    val homeFeed: String,
    val homeContinue: String,
    val homeTodayTasks: String,
    val homeGoals: String,
    val homeRecentSessions: String,
    val homeMasteryOverview: String,
    // Feed / goals headers.
    val feedTitle: String,
    val feedSubtitle: String,
    val goalsTitle: String,
    val goalsTracking: String,
    val goalsCompleted: String,
    val goalsCreate: String,
    val goalsNew: String,
    // Language + feed periodic + TTS settings (v0.19.0).
    val language: String,
    val languageDesc: String,
    val feedPeriodic: String,
    val feedPeriodicDesc: String,
    val ttsTitle: String,
    val ttsDesc: String,
    val ttsModeSystem: String,
    val ttsModeModel: String,
    val ttsBaseUrl: String,
    val ttsModel: String,
    val ttsVoice: String,
    val ttsCustomVoice: String,
    val classmateVoice: String,
    val classmateVoiceDesc: String,
    // About.
    val version: String,
    val aboutTagline: String,
) {
    /** Every string, for completeness checks in tests. */
    fun values(): List<String> = listOf(
        appName, tabCabin, tabCourses, tabAsk, tabReview, tabMine,
        save, cancel, delete, back, settings, edit, add, create,
        close, confirm, retry, searchSettings,
        catModel, catLearn, catAppearance, catData, catAbout,
        homeFeed, homeContinue, homeTodayTasks, homeGoals,
        homeRecentSessions, homeMasteryOverview,
        feedTitle, feedSubtitle, goalsTitle, goalsTracking,
        goalsCompleted, goalsCreate, goalsNew,
        language, languageDesc, feedPeriodic, feedPeriodicDesc,
        ttsTitle, ttsDesc, ttsModeSystem, ttsModeModel, ttsBaseUrl,
        ttsModel, ttsVoice, ttsCustomVoice, classmateVoice,
        classmateVoiceDesc, version, aboutTagline,
    )
}

object Strings {

    val zh: AppStrings = AppStrings(
        appName = "COGNARA",
        tabCabin = "学习舱",
        tabCourses = "课程",
        tabAsk = "问老师",
        tabReview = "复习",
        tabMine = "我的",
        save = "保存",
        cancel = "取消",
        delete = "删除",
        back = "返回",
        settings = "设置",
        edit = "编辑",
        add = "添加",
        create = "创建",
        close = "关闭",
        confirm = "确定",
        retry = "重试",
        searchSettings = "搜索设置（例如：密钥 / 主题 / 动效）",
        catModel = "模型与 Agent",
        catLearn = "学习偏好",
        catAppearance = "外观与动效",
        catData = "资料与数据",
        catAbout = "关于",
        homeFeed = "动态",
        homeContinue = "继续学习",
        homeTodayTasks = "今日任务",
        homeGoals = "学习目标",
        homeRecentSessions = "最近会话",
        homeMasteryOverview = "掌握度概览",
        feedTitle = "动态",
        feedSubtitle = "按你的方针现写的学习卡片",
        goalsTitle = "目标",
        goalsTracking = "追踪中",
        goalsCompleted = "已完成",
        goalsCreate = "创建目标",
        goalsNew = "新建目标",
        language = "界面语言",
        languageDesc = "界面文案与模型回复语言；正文设置项暂以中文为主",
        feedPeriodic = "动态定时生成",
        feedPeriodicDesc = "在后台按周期现写新的动态卡片，不必打开动态页",
        ttsTitle = "语音",
        ttsDesc = "朗读与课堂讲授的声音来源",
        ttsModeSystem = "系统语音",
        ttsModeModel = "模型语音",
        ttsBaseUrl = "语音接口地址",
        ttsModel = "语音模型名",
        ttsVoice = "音色",
        ttsCustomVoice = "自定义/克隆音色ID（服务商支持时）",
        classmateVoice = "AI 同学语音",
        classmateVoiceDesc = "课堂与圆桌中 AI 同学开口说话；关闭后只显示文字",
        version = "版本",
        aboutTagline = "一个学习者，完整的模型，真正的掌握。",
    )

    val en: AppStrings = AppStrings(
        appName = "COGNARA",
        tabCabin = "Cabin",
        tabCourses = "Courses",
        tabAsk = "Ask",
        tabReview = "Review",
        tabMine = "Mine",
        save = "Save",
        cancel = "Cancel",
        delete = "Delete",
        back = "Back",
        settings = "Settings",
        edit = "Edit",
        add = "Add",
        create = "Create",
        close = "Close",
        confirm = "OK",
        retry = "Retry",
        searchSettings = "Search settings (e.g. key / theme / motion)",
        catModel = "Models & Agent",
        catLearn = "Learning",
        catAppearance = "Appearance",
        catData = "Sources & Data",
        catAbout = "About",
        homeFeed = "Feed",
        homeContinue = "Continue learning",
        homeTodayTasks = "Today's tasks",
        homeGoals = "Learning goals",
        homeRecentSessions = "Recent sessions",
        homeMasteryOverview = "Mastery overview",
        feedTitle = "Feed",
        feedSubtitle = "Learning cards written to your brief",
        goalsTitle = "Goals",
        goalsTracking = "Tracking",
        goalsCompleted = "Completed",
        goalsCreate = "Create a goal",
        goalsNew = "New goal",
        language = "Language",
        languageDesc = "UI language and model reply language; " +
            "some setting details remain Chinese for now",
        feedPeriodic = "Periodic feed generation",
        feedPeriodicDesc = "Write new feed cards in the background " +
            "on a schedule, without opening the feed",
        ttsTitle = "Voice",
        ttsDesc = "Voice source for read-aloud and classroom narration",
        ttsModeSystem = "System voice",
        ttsModeModel = "Model voice",
        ttsBaseUrl = "Voice API base URL",
        ttsModel = "Voice model",
        ttsVoice = "Voice",
        ttsCustomVoice = "Custom/cloned voice ID (if provider supports it)",
        classmateVoice = "AI classmate voice",
        classmateVoiceDesc = "AI classmates speak in class and " +
            "roundtable; off shows text only",
        version = "Version",
        aboutTagline = "One learner. Full model. Real mastery.",
    )

    /** "en" selects English; anything else (incl. "zh") is Chinese. */
    fun of(language: String): AppStrings =
        if (language.trim().lowercase() == "en") en else zh
}
