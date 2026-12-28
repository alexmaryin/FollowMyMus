package io.github.alexmaryin.followmymus

import io.github.alexmaryin.followmymus.core.FollowMyMusApp
import io.github.alexmaryin.followmymus.core.image.installCoverImageLoader
import org.koin.plugin.module.dsl.startKoin

fun initKoin() {
    startKoin<FollowMyMusApp> {
        printLogger()
    }
    installCoverImageLoader()
}
