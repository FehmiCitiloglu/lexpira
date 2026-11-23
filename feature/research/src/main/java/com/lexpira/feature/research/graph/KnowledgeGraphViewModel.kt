package com.lexpira.feature.research.graph

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.graph.GraphNode
import com.lexpira.core.annotation.graph.KnowledgeGraph
import com.lexpira.core.annotation.graph.KnowledgeGraphBuilder
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.repository.ResearchLinkRepository
import com.lexpira.core.annotation.repository.ResearchNotebookRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.document.DocumentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class KnowledgeGraphViewModel @Inject constructor(
    private val notebookRepository: ResearchNotebookRepository,
    private val linkRepository: ResearchLinkRepository,
    private val documentRepository: DocumentRepository,
    private val timeProvider: TimeProvider,
    private val preferencesSource: UserPreferenceSource,
) : ViewModel() {

    data class UiState(
        val isLoading: Boolean = true,
        val graph: KnowledgeGraph = KnowledgeGraph(emptyList(), emptyList()),
        val activeRelationTypes: Set<RelationType> = DEFAULT_GRAPH_RELATIONS,
        val showIsolatedNodes: Boolean = false,
        val selectedNodeKey: String? = null,
        val allNotes: List<Annotation> = emptyList(),
        val allRelations: List<AnnotationRelation> = emptyList(),
        val documentTitles: Map<String, String> = emptyMap(),
        val message: String? = null,
    ) {
        val selectedNode: GraphNode?
            get() = selectedNodeKey?.let { graph.nodeByKey(it) }

        val selectedAnnotation: Annotation?
            get() {
                val node = selectedNode ?: return null
                if (node.refType != RefType.ANNOTATION) return null
                return allNotes.firstOrNull { it.id.value == node.id }
            }

        val selectedRelations: List<AnnotationRelation>
            get() {
                val node = selectedNode ?: return emptyList()
                return allRelations.filter { rel ->
                    (rel.fromType == node.refType && rel.fromId == node.id) ||
                        (rel.toType == node.refType && rel.toId == node.id)
                }
            }
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val strings = preferencesSource.currentStrings()
            val (notes, docs, relations) = withContext(Dispatchers.IO) {
                val loadedNotes = notebookRepository.query(ResearchFilter(), ResearchSortOrder.BY_DATE_DESC)
                val loadedDocs = documentRepository.observeLibrary(LibrarySort.TITLE_ASC).first()
                    .associate { it.id.value to it.title }
                val loadedRels = linkRepository.allRelations()
                Triple(loadedNotes, loadedDocs, loadedRels)
            }
            _uiState.update { state ->
                val graph = KnowledgeGraphBuilder.build(
                    annotations = notes,
                    documentTitles = docs,
                    relations = relations,
                    includedRelationTypes = state.activeRelationTypes,
                    includeIsolatedNodes = state.showIsolatedNodes,
                    standaloneLabel = strings.research.workspace2.synthesisNoteBadge,
                )
                val keptSelection = state.selectedNodeKey?.takeIf { graph.nodeByKey(it) != null }
                state.copy(
                    isLoading = false,
                    graph = graph,
                    allNotes = notes,
                    allRelations = relations,
                    documentTitles = docs,
                    selectedNodeKey = keptSelection,
                )
            }
        }
    }

    fun toggleRelationType(type: RelationType) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            _uiState.update { state ->
                val next = if (type in state.activeRelationTypes) {
                    (state.activeRelationTypes - type).ifEmpty { DEFAULT_GRAPH_RELATIONS }
                } else {
                    state.activeRelationTypes + type
                }
                val graph = KnowledgeGraphBuilder.build(
                    annotations = state.allNotes,
                    documentTitles = state.documentTitles,
                    relations = state.allRelations,
                    includedRelationTypes = next,
                    includeIsolatedNodes = state.showIsolatedNodes,
                    standaloneLabel = strings.research.workspace2.synthesisNoteBadge,
                )
                state.copy(
                    activeRelationTypes = next,
                    graph = graph,
                    selectedNodeKey = state.selectedNodeKey?.takeIf { graph.nodeByKey(it) != null },
                )
            }
        }
    }

    fun toggleShowIsolatedNodes() {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            _uiState.update { state ->
                val nextShow = !state.showIsolatedNodes
                val graph = KnowledgeGraphBuilder.build(
                    annotations = state.allNotes,
                    documentTitles = state.documentTitles,
                    relations = state.allRelations,
                    includedRelationTypes = state.activeRelationTypes,
                    includeIsolatedNodes = nextShow,
                    standaloneLabel = strings.research.workspace2.synthesisNoteBadge,
                )
                state.copy(showIsolatedNodes = nextShow, graph = graph)
            }
        }
    }

    fun selectNode(nodeKey: String?) {
        _uiState.update { it.copy(selectedNodeKey = nodeKey) }
    }

    fun addRelation(fromId: AnnotationId, toId: AnnotationId, relation: RelationType) {
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            when (
                val res = linkRepository.link(
                    fromType = RefType.ANNOTATION,
                    fromId = fromId.value,
                    relation = relation,
                    toType = RefType.ANNOTATION,
                    toId = toId.value,
                    createdAt = timeProvider.nowMillis(),
                )
            ) {
                is AppResult.Ok -> {
                    _uiState.update { it.copy(message = strings.research.relationAdded) }
                    refresh()
                }
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(message = strings.formatAppError(res.error, strings.research.relationAddFailed))
                    }
                }
            }
        }
    }

    fun removeRelation(relationId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            linkRepository.unlink(relationId)
            refresh()
        }
    }

    fun clearMessage() = _uiState.update { it.copy(message = null) }

    companion object {
        val DEFAULT_GRAPH_RELATIONS: Set<RelationType> = setOf(
            RelationType.SUPPORTS,
            RelationType.CONTRADICTS,
            RelationType.EXPLAINS,
            RelationType.DERIVED_FROM,
            RelationType.REFERENCES,
            RelationType.RELATED_TO,
        )
    }
}
