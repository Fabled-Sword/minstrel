package com.fabledsword.minstrel.player.ui

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.fabledsword.minstrel.nav.HERO_KEY_NOW_PLAYING_COVER
import com.fabledsword.minstrel.nav.LocalAnimatedContentScope
import com.fabledsword.minstrel.nav.LocalSharedTransitionScope

/**
 * The shared-element modifier that carries the playing song's cover
 * between the mini player and Now Playing, so opening Now Playing grows
 * the small cover into the large one. Outside a shared transition (a
 * preview, a test) it is a plain Modifier.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun nowPlayingCoverHero(): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val animatedScope = LocalAnimatedContentScope.current
    if (sharedScope == null || animatedScope == null) return Modifier
    return with(sharedScope) {
        Modifier.sharedElement(
            sharedContentState = rememberSharedContentState(key = HERO_KEY_NOW_PLAYING_COVER),
            animatedVisibilityScope = animatedScope,
        )
    }
}
