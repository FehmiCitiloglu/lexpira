package com.lexpira.core.dictionary.di

import android.content.Context
import com.lexpira.core.dictionary.domain.*
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.dictionary.pack.*
import com.lexpira.core.dictionary.provider.BuiltInAcademicLexicon
import com.lexpira.core.dictionary.provider.SqliteDictionaryDataProviderFactory
import com.lexpira.core.dictionary.repository.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DictionaryModule {
    @Provides @Singleton fun languageTools(tools: com.lexpira.core.dictionary.language.MlKitLanguageTools): com.lexpira.core.dictionary.language.LanguageTools = tools
    @Provides @Singleton fun normalizer(): WordNormalizer = DefaultWordNormalizer()
    @Provides @Singleton fun packs(@ApplicationContext context: Context): DictionaryPackManager =
        DictionaryPackManagerImpl(File(context.filesDir, "dictionary-packs"),
            ImportDirPackSourceResolver(File(context.cacheDir, "dictionary-imports")))

    @Provides @Singleton fun dictionary(
        @ApplicationContext context: Context,
        packs: DictionaryPackManager,
        normalizer: WordNormalizer,
    ): DictionaryRepository = DefaultDictionaryRepository(
        packs, SqliteDictionaryDataProviderFactory(File(context.filesDir, "dictionary-packs")),
        lemmaLookup = LemmaLookup { form, language ->
            normalizer.lemmatize(form, language).let { listOfNotNull(it.primary) + it.alternatives }
        },
        formNormalizer = FormNormalizer(normalizer::normalize),
        builtInProviders = listOf(BuiltInAcademicLexicon.provider()),
    )
    @Provides fun vocabulary(repository: RoomVocabularyCaptureRepository): VocabularyCaptureRepository = repository
}
