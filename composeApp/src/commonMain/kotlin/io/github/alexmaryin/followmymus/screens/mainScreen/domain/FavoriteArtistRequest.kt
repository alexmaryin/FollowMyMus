package io.github.alexmaryin.followmymus.screens.mainScreen.domain

data class FavoriteArtistRequest(
    val artistId: String,
    val artistName: String,
    val sourcePageIndex: Int
)
