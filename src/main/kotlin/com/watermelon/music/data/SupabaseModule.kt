package com.watermelon.music.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.gotrue.Auth
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import kotlinx.serialization.json.Json

object SupabaseModule {
    // Both are public: this key only identifies the app, the database rules decide who sees what.
    private const val SUPABASE_URL = "https://xljlceoircpibojirxob.supabase.co"
    private const val SUPABASE_KEY = "sb_publishable_3HPQo7vHJDlNRnq9xz9gow_F9ElXjSG"

    val client: SupabaseClient by lazy {
        createSupabaseClient(
            supabaseUrl = SUPABASE_URL,
            supabaseKey = SUPABASE_KEY
        ) {
            defaultSerializer = KotlinXSerializer(Json { ignoreUnknownKeys = true })
            install(Auth)
            install(Postgrest)
        }
    }
}
