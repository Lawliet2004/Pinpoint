package com.pinpoint.app.di

import android.content.Context
import com.pinpoint.app.ai.EmbeddingProvider
import com.pinpoint.app.ai.LiteRtLmEmbedder
import com.pinpoint.app.data.db.PinpointDatabaseHelper
import com.pinpoint.app.data.db.VectorRepository
import com.pinpoint.app.data.prefs.SettingsRepository
import com.pinpoint.app.indexer.FileContentPreparer

class AppContainer(context: Context) {
    val settingsRepository = SettingsRepository(context)
    val dbHelper = PinpointDatabaseHelper(context, settingsRepository.settings.value.embeddingDim)
    val vectorRepository = VectorRepository(context, dbHelper)
    val embedder: EmbeddingProvider = LiteRtLmEmbedder(context)
    val contentPreparer = FileContentPreparer(context)
}
