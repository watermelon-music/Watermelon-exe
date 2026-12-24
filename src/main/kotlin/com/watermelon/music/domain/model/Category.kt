package com.watermelon.music.domain.model

data class Category(
    val id: String,
    val title: String,
    val query: String,
    /** Asked one by one while the row still has room; broad searches mostly return hour-long mixes. */
    val more: List<String> = emptyList()
)

val HOME_CATEGORIES = listOf(
    Category("hollywood", "Hollywood", "english trending songs", listOf("english hit songs")),
    Category("bollywood", "Bollywood", "bollywood trending songs", listOf("hindi hit songs")),
    Category("pop", "Pop", "pop music trending", listOf("pop hit songs")),
    Category("rock", "Rock", "rock music", listOf("rock hit songs", "classic rock songs")),
    Category("jazz", "Jazz & Blues", "jazz classic songs", listOf("blues songs", "nina simone songs", "b.b. king songs", "louis armstrong songs")),
    Category("classical", "Classical", "mozart", listOf("beethoven piano", "chopin nocturne", "vivaldi four seasons", "debussy")),
    Category("hiphop", "Hip-Hop", "hip hop music", listOf("hip hop hit songs", "rap songs")),
    Category("electronic", "Electronic", "electronic music", listOf("edm hit songs", "house songs"))
)
