package io.github.haukist.moodyou.ui.navigation

import androidx.compose.runtime.saveable.Saver
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.time.LocalDate

internal const val MAX_BACK_STACK_DEPTH = 16

internal enum class ExternalTarget {
  STATS,
  GOALS,
  MILESTONES,
  MEMORIES,
  ;

  companion object {
    fun parse(raw: String?): ExternalTarget? = entries.firstOrNull { it.name == raw }
  }
}

internal fun resolveExternalTarget(target: ExternalTarget): Pair<MainTab?, MoodYouRoute?> =
  when (target) {
    ExternalTarget.STATS -> MainTab.STATS to null
    ExternalTarget.GOALS -> MainTab.GOALS to null
    ExternalTarget.MILESTONES -> null to MoodYouRoute.Milestones
    ExternalTarget.MEMORIES -> null to MoodYouRoute.Memories
  }

/** Pending navigation from an external widget or notification while an Editor guard resolves. */
@Serializable
internal sealed interface PendingExternalNavigation {
  @Serializable
  @SerialName("quick_entry")
  data class QuickEntry(
    val preselectedMoodId: Long?,
    val requestNonce: Long,
    // Defaulted so navigation state saved by older builds still decodes.
    val preselectedActivityIds: Set<Long> = emptySet(),
  ) : PendingExternalNavigation

  @Serializable
  @SerialName("target_route")
  data class TargetRoute(val target: ExternalTarget) : PendingExternalNavigation
}

internal object LocalDateEpochDaySerializer : KSerializer<LocalDate> {
  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("LocalDateEpochDay", PrimitiveKind.LONG)

  override fun serialize(encoder: Encoder, value: LocalDate) {
    encoder.encodeLong(value.toEpochDay())
  }

  override fun deserialize(decoder: Decoder): LocalDate =
    LocalDate.ofEpochDay(decoder.decodeLong())
}

@Serializable
internal data class MoodYouBackStackEntry(
  val id: Long,
  val route: MoodYouRoute,
)

@Serializable
internal data class MoodYouBackStackState(
  val entries: List<MoodYouBackStackEntry>,
  val nextId: Long,
)

internal fun initialMoodYouBackStackState(): MoodYouBackStackState =
  MoodYouBackStackState(
    entries = listOf(MoodYouBackStackEntry(id = 0L, route = MoodYouRoute.MainTabs)),
    nextId = 1L,
  )

private val routeJson = Json {
  ignoreUnknownKeys = true
  encodeDefaults = true
}

internal fun normalizeBackStackEntries(
  entries: List<MoodYouBackStackEntry>,
  nextId: Long,
): MoodYouBackStackState {
  val maxExistingId = entries.filter { it.id >= 0L }.maxOfOrNull { it.id } ?: -1L
  var nextAlloc = maxOf(nextId, maxExistingId + 1L, 1L)
  if (entries.isEmpty()) {
    val rootId = if (nextId > 0L) nextId else 0L
    return MoodYouBackStackState(
      entries = listOf(MoodYouBackStackEntry(id = rootId, route = MoodYouRoute.MainTabs)),
      nextId = maxOf(nextAlloc, rootId + 1L),
    )
  }

  val seenIds = HashSet<Long>(entries.size)
  val uniqueEntries = entries.map { entry ->
    if (entry.id >= 0L && seenIds.add(entry.id)) {
      entry
    } else {
      val freshId = nextAlloc++
      seenIds.add(freshId)
      entry.copy(id = freshId)
    }
  }
  val root = uniqueEntries.firstOrNull { it.route == MoodYouRoute.MainTabs }
    ?: MoodYouBackStackEntry(
      id = if (0L !in seenIds) 0L else nextAlloc++,
      route = MoodYouRoute.MainTabs,
    )
  val tail = uniqueEntries
    .filterNot { it.route == MoodYouRoute.MainTabs }
    .takeLast(MAX_BACK_STACK_DEPTH - 1)
  val normalized = listOf(root) + tail
  val minNextId = (normalized.maxOfOrNull { it.id } ?: 0L) + 1L
  return MoodYouBackStackState(entries = normalized, nextId = maxOf(nextAlloc, minNextId))
}

internal fun encodeMoodYouBackStack(state: MoodYouBackStackState): String =
  routeJson.encodeToString(state)

internal fun decodeMoodYouBackStack(raw: String): MoodYouBackStackState {
  if (raw.isBlank()) return initialMoodYouBackStackState()
  val decoded = runCatching {
    routeJson.decodeFromString<MoodYouBackStackState>(raw)
  }.getOrNull() ?: return initialMoodYouBackStackState()
  if (decoded.entries.isEmpty()) return initialMoodYouBackStackState()
  return normalizeBackStackEntries(decoded.entries, decoded.nextId)
}

/**
 * Pushes [route] onto [state]:
 * - Pushing [MoodYouRoute.MainTabs] resets the stack back to its root entry.
 * - Pushing the identical top route is a no-op.
 * - Pushing an [MoodYouRoute.Editor] while an Editor is already on top replaces the top Editor.
 * - Non-root stack growth is bounded by [MAX_BACK_STACK_DEPTH].
 */
internal fun pushMoodYouRoute(
  state: MoodYouBackStackState,
  route: MoodYouRoute,
): MoodYouBackStackState {
  val base = normalizeBackStackEntries(state.entries, state.nextId)
  if (route == MoodYouRoute.MainTabs) {
    return base.copy(entries = listOf(base.entries.first()))
  }
  val top = base.entries.last()
  if (top.route == route) return base

  val pushed = MoodYouBackStackEntry(id = base.nextId, route = route)
  return if (route is MoodYouRoute.Editor && top.route is MoodYouRoute.Editor) {
    MoodYouBackStackState(
      entries = base.entries.dropLast(1) + pushed,
      nextId = base.nextId + 1L,
    )
  } else {
    normalizeBackStackEntries(base.entries + pushed, base.nextId + 1L)
  }
}

internal fun resetMoodYouBackStack(
  state: MoodYouBackStackState,
  target: MoodYouRoute? = null,
): MoodYouBackStackState {
  val base = normalizeBackStackEntries(state.entries, state.nextId)
  val root = base.entries.first()
  if (target == null || target == MoodYouRoute.MainTabs) {
    return base.copy(entries = listOf(root))
  }
  val targetEntry = MoodYouBackStackEntry(id = base.nextId, route = target)
  return MoodYouBackStackState(entries = listOf(root, targetEntry), nextId = base.nextId + 1L)
}

internal data class EditorSaveExit(
  val backStack: MoodYouBackStackState,
  val selectEntriesTab: Boolean,
)

/**
 * Where to go after the editor at [editorEntryId] saved successfully. A stale callback (that
 * editor is no longer on top) changes nothing. A quick entry flagged with
 * [MoodYouRoute.Editor.showEntriesAfterSave] resets to the root tabs and selects Entries; any
 * other editor pops back to the screen underneath.
 */
internal fun exitAfterEditorSave(
  state: MoodYouBackStackState,
  editorEntryId: Long,
): EditorSaveExit {
  val top = state.entries.lastOrNull()
  if (top?.id != editorEntryId) return EditorSaveExit(state, selectEntriesTab = false)
  val route = top.route
  return if (route is MoodYouRoute.Editor && route.showEntriesAfterSave) {
    EditorSaveExit(resetMoodYouBackStack(state), selectEntriesTab = true)
  } else {
    EditorSaveExit(popMoodYouRoute(state, expectedEntryId = editorEntryId), selectEntriesTab = false)
  }
}

/**
 * Pops the top route from [state]. When [expectedEntryId] is provided, only pops if the
 * current top entry matches [expectedEntryId], making repeated or stale back callbacks idempotent.
 */
internal fun popMoodYouRoute(
  state: MoodYouBackStackState,
  expectedEntryId: Long? = null,
): MoodYouBackStackState {
  if (expectedEntryId != null && state.entries.lastOrNull()?.id != expectedEntryId) {
    return state
  }
  if (state.entries.size <= 1) {
    if (state.entries.firstOrNull()?.route == MoodYouRoute.MainTabs) {
      return state
    }
    val rootId = maxOf(state.nextId, (state.entries.maxOfOrNull { it.id } ?: 0L) + 1L, 1L)
    return MoodYouBackStackState(
      entries = listOf(MoodYouBackStackEntry(id = rootId, route = MoodYouRoute.MainTabs)),
      nextId = rootId + 1L,
    )
  }
  return state.copy(entries = state.entries.dropLast(1))
}

internal val MoodYouBackStackSaver: Saver<MoodYouBackStackState, String> = Saver(
  save = { state -> encodeMoodYouBackStack(state) },
  restore = { raw -> decodeMoodYouBackStack(raw) },
)

internal val PendingExternalNavigationSaver: Saver<PendingExternalNavigation?, String> = Saver(
  save = { nav -> if (nav == null) "" else routeJson.encodeToString(nav) },
  restore = { raw ->
    if (raw.isBlank()) null
    else runCatching { routeJson.decodeFromString<PendingExternalNavigation>(raw) }.getOrNull()
  },
)
