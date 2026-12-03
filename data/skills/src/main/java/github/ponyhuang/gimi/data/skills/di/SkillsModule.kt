package github.ponyhuang.gimi.data.skills.di

import android.content.Context
import androidx.core.net.toUri
import com.google.adk.kt.skills.SkillSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import github.ponyhuang.gimi.core.storage.ManagedDirectorySpec
import github.ponyhuang.gimi.core.storage.StorageRegistry
import github.ponyhuang.gimi.data.skills.LinuxSkillRepository
import github.ponyhuang.gimi.data.skills.LinuxSkillSource
import github.ponyhuang.gimi.data.skills.SkillArchiveReader
import github.ponyhuang.gimi.data.skills.SkillArchiveStore
import github.ponyhuang.gimi.data.skills.SkillsStorage
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryStorage
import github.ponyhuang.gimi.domain.skills.repository.SkillRepository
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object SkillsModule {
    @Provides
    @Singleton
    internal fun provideArchiveStore(registry: StorageRegistry): SkillArchiveStore =
        SkillArchiveStore(registry.resolve(SkillsStorage.IMPORTS_ID))

    @Provides
    @IntoSet
    internal fun provideImportsDirectorySpec(): ManagedDirectorySpec = SkillsStorage.Imports

    @Provides
    @Singleton
    internal fun provideSkillRepository(
        @ApplicationContext context: Context,
        okHttpClient: OkHttpClient,
        library: SkillLibraryStorage,
        archives: SkillArchiveStore,
        source: LinuxSkillSource,
    ): SkillRepository = LinuxSkillRepository(
        archives = archives,
        archiveReader = SkillArchiveReader(okHttpClient) { uri -> context.contentResolver.openInputStream(uri.toUri()) },
        library = library,
        source = source,
    )

    @Provides
    @Singleton
    internal fun provideLinuxSkillSource(library: SkillLibraryStorage, archives: SkillArchiveStore): LinuxSkillSource =
        LinuxSkillSource(library, archives)

    @Provides
    internal fun provideSkillSource(source: LinuxSkillSource): SkillSource = source
}
