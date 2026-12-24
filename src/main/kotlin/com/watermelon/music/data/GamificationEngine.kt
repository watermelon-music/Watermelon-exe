package com.watermelon.music.data

/** Reads the plan the server gives. */
object GamificationEngine {
    fun planDisplayLabel(plan: String?): String = when (plan?.uppercase()) {
        "PREMIUM_INDIVIDUAL" -> "Premium Individual"
        "PREMIUM_FAMILY" -> "Premium Family"
        "STUDENT" -> "Student"
        else -> "Free"
    }

    fun isPremium(plan: String?): Boolean = plan?.uppercase() in listOf("PREMIUM_INDIVIDUAL", "PREMIUM_FAMILY", "STUDENT")
}
