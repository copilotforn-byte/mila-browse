package com.milagrobrowser.app

/** Product capacity limits shared by profile storage, browser sessions and renderer policy. */
internal object MilaBrowserLimits {
    const val MAX_PROFILES = 20
    const val MAX_TABS_PER_PROFILE = 20
    const val MAX_WARM_BACKGROUND_TABS = 5
}
