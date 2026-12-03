package github.ponyhuang.gimi.domain.modelcatalog.usecase

import github.ponyhuang.gimi.domain.modelcatalog.model.DefaultModelSettings
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelSelection
import github.ponyhuang.gimi.domain.modelcatalog.model.ModelServiceInstance
import github.ponyhuang.gimi.domain.modelcatalog.repository.ModelCatalogRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.combine

class ObserveDefaultModelSettingsUseCase @Inject constructor(
    private val repository: ModelCatalogRepository,
) {
    operator fun invoke() = combine(
        combine(
            repository.observeInstances(),
            repository.observeAssistantSelection(),
            repository.observeFastSelection(),
            repository.observeSpeechSelection(),
            repository.observeTtsSelection(),
        ) { instances, assistant, fast, speech, tts ->
            PartialSettings(instances, assistant, fast, speech, tts)
        },
        repository.observeTtsVoice(),
    ) { partial, voiceId ->
        DefaultModelSettings(
            instances = partial.instances,
            assistantSelection = partial.assistant,
            fastSelection = partial.fast,
            speechSelection = partial.speech,
            ttsSelection = partial.tts,
            ttsVoiceId = voiceId,
        )
    }

    private data class PartialSettings(
        val instances: List<ModelServiceInstance>,
        val assistant: ModelSelection?,
        val fast: ModelSelection?,
        val speech: ModelSelection?,
        val tts: ModelSelection?,
    )
}

class UpdateDefaultModelSettingsUseCase @Inject constructor(
    private val repository: ModelCatalogRepository,
) {
    fun assistant(selection: ModelSelection) = repository.selectAssistantModel(selection)
    fun fast(selection: ModelSelection) = repository.selectFastModel(selection)
    fun speech(selection: ModelSelection) = repository.selectSpeechModel(selection)
    fun tts(selection: ModelSelection) = repository.selectTtsModel(selection)
    fun voice(voiceId: String) = repository.selectTtsVoice(voiceId)
}
