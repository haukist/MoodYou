package io.github.haukist.moodyou.ui.screens.goals

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import io.github.haukist.moodyou.domain.GoalCalculator
import io.github.haukist.moodyou.domain.GoalPreset
import io.github.haukist.moodyou.domain.GoalPresets
import io.github.haukist.moodyou.domain.GoalProgress
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale
import java.time.LocalDate

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GoalsScreen(
  goals: List<GoalEntity>,
  activities: List<ActivityEntity>,
  allEntries: List<EntryWithDetails>,
  startOfWeek: WeekStartDay,
  onAddGoalExistingActivity: (activityId: Long, title: String, repeatType: String, targetCount: Int) -> Unit,
  onAddGoalNewActivity: (activityName: String, iconKey: String, goalTitle: String, repeatType: String, targetCount: Int) -> Unit,
  onAdoptPreset: (GoalPreset) -> Unit,
  onQuickLogGoal: (GoalEntity) -> Unit,
  onLogGoalWithEditor: (GoalEntity) -> Unit,
  onSetGoalArchived: (Long, Boolean) -> Unit,
  onDeleteGoal: (Long) -> Unit,
  bottomContentPadding: PaddingValues,
  modifier: Modifier = Modifier,
) {
  val today = remember { LocalDate.now() }
  val activityById = remember(activities) { activities.associateBy { it.id } }
  var showArchived by remember { mutableStateOf(false) }
  var showCreateDialog by remember { mutableStateOf(false) }
  var pendingDelete by remember { mutableStateOf<GoalEntity?>(null) }

  val filteredGoals = remember(goals, showArchived) {
    goals.filter { it.isArchived == showArchived }
  }

  val progressList = remember(filteredGoals, activityById, allEntries, today, startOfWeek) {
    filteredGoals.map { goal ->
      GoalCalculator.calculateProgress(
        goal = goal,
        activity = activityById[goal.activityId],
        entries = allEntries,
        today = today,
        startOfWeek = startOfWeek,
      )
    }
  }

  val activeProgressAll = remember(goals, activityById, allEntries, today, startOfWeek) {
    goals.filter { !it.isArchived }.map { goal ->
      GoalCalculator.calculateProgress(
        goal = goal,
        activity = activityById[goal.activityId],
        entries = allEntries,
        today = today,
        startOfWeek = startOfWeek,
      )
    }
  }
  val metActiveCount = activeProgressAll.count { it.isCurrentPeriodMet }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    // Only the status bar is inset here; the bottom is handled by bottomContentPadding from the
    // tab host, so the content padding below replaces the former statusBarsPadding().
    contentWindowInsets = WindowInsets.statusBars,
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { showCreateDialog = true },
        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
        text = { Text("目標を追加") },
        modifier = Modifier
          .padding(bottom = bottomContentPadding.calculateBottomPadding())
          .springPressScale(),
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      Text(
        text = "目標・習慣",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
      )
      SingleChoiceSegmentedButtonRow(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 4.dp),
      ) {
        SegmentedButton(
          selected = !showArchived,
          onClick = { showArchived = false },
          shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
        ) { Text("進行中", maxLines = 1) }
        SegmentedButton(
          selected = showArchived,
          onClick = { showArchived = true },
          shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
        ) { Text("アーカイブ", maxLines = 1) }
      }

      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
          start = 16.dp,
          end = 16.dp,
          top = 4.dp,
          bottom = bottomContentPadding.calculateBottomPadding() + 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        if (!showArchived && activeProgressAll.isNotEmpty()) {
          item(key = "goals_summary") {
            val overallFraction by animateFloatAsState(
              targetValue = metActiveCount.toFloat() / activeProgressAll.size.coerceAtLeast(1),
              animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
              label = "goalsSummary",
            )
            Surface(
              shape = RoundedCornerShape(28.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLowest,
              tonalElevation = 1.dp,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(18.dp),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Box(
                    modifier = Modifier
                      .size(40.dp)
                      .clip(CircleShape)
                      .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Flag,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                  }
                  Spacer(Modifier.width(12.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "進行中の目標",
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.Bold,
                    )
                    Text(
                      text = "${activeProgressAll.size}件中 ${metActiveCount}件を達成済み",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                  progress = { overallFraction },
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape),
                )
              }
            }
          }
        }

        if (progressList.isEmpty()) {
          item(key = "goals_empty") {
            Surface(
              shape = RoundedCornerShape(28.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Flag,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(42.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                  text = if (showArchived) "アーカイブ済みの目標はありません" else "毎日の習慣・目標を設定しましょう",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                  text = if (showArchived) {
                    "アーカイブした目標はここに表示され、いつでも復元できます。"
                  } else {
                    "運動・睡眠・読書などアクティビティと連動して連続記録やランクを育てられます。"
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!showArchived) {
                  Spacer(Modifier.height(16.dp))
                  Button(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.springPressScale(),
                  ) {
                    Text("最初の目標を作る")
                  }
                }
              }
            }
          }

          if (!showArchived) {
            item(key = "goal_presets_card") {
              PresetChallengesCard(
                existingTitles = goals.map { it.title }.toSet(),
                onAdoptPreset = onAdoptPreset,
              )
            }
          }
        } else {
          items(progressList, key = { it.goal.id }) { progress ->
            GoalProgressCard(
              progress = progress,
              onQuickLog = { onQuickLogGoal(progress.goal) },
              onDetailedLog = { onLogGoalWithEditor(progress.goal) },
              onToggleArchive = { onSetGoalArchived(progress.goal.id, !progress.goal.isArchived) },
              onDelete = { pendingDelete = progress.goal },
              modifier = Modifier.animateItem(
                fadeInSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
              ),
            )
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    CreateGoalDialog(
      activities = activities.filter { !it.isArchived },
      existingGoalTitles = goals.map { it.title }.toSet(),
      onDismiss = { showCreateDialog = false },
      onAdoptPreset = { preset ->
        onAdoptPreset(preset)
        showCreateDialog = false
      },
      onCreateWithExistingActivity = { actId, title, repeat, count ->
        onAddGoalExistingActivity(actId, title, repeat, count)
        showCreateDialog = false
      },
      onCreateWithNewActivity = { actName, iconKey, title, repeat, count ->
        onAddGoalNewActivity(actName, iconKey, title, repeat, count)
        showCreateDialog = false
      },
    )
  }

  pendingDelete?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDelete = null },
      title = { Text("目標を削除しますか？") },
      text = { Text("「${target.title}」を削除します。これまでの記録ログ自体は残ります。") },
      confirmButton = {
        TextButton(
          onClick = {
            onDeleteGoal(target.id)
            pendingDelete = null
          }
        ) { Text("削除", color = MaterialTheme.colorScheme.error) }
      },
      dismissButton = {
        TextButton(onClick = { pendingDelete = null }) { Text("キャンセル") }
      },
    )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GoalProgressCard(
  progress: GoalProgress,
  onQuickLog: () -> Unit,
  onDetailedLog: () -> Unit,
  onToggleArchive: () -> Unit,
  onDelete: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val animatedFraction by animateFloatAsState(
    targetValue = progress.fraction,
    animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
    label = "goalFraction",
  )
  val iconColor by animateColorAsState(
    targetValue = if (progress.isCurrentPeriodMet) {
      MaterialTheme.colorScheme.primary
    } else {
      MaterialTheme.colorScheme.onSurfaceVariant
    },
    animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
    label = "goalMetColor",
  )

  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    tonalElevation = 1.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Box(
          modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(
              if (progress.isCurrentPeriodMet) MaterialTheme.colorScheme.primaryContainer
              else MaterialTheme.colorScheme.surfaceContainerLow
            ),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = ActivityIconCatalog.resolve(progress.activity?.iconKey ?: "star"),
            contentDescription = null,
            tint = if (progress.isCurrentPeriodMet) {
              MaterialTheme.colorScheme.onPrimaryContainer
            } else {
              iconColor
            },
          )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = progress.goal.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = GoalCalculator.repeatSummaryLabel(progress.goal),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.SemiBold,
            )
            progress.activity?.let { act ->
              Text(
                text = "・${act.name}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.tertiaryContainer,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.EmojiEvents,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onTertiaryContainer,
              modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = progress.rank.label,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
          }
        }
      }

      Spacer(Modifier.height(12.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "${progress.periodLabel}の進捗: ${progress.currentPeriodCount} / ${progress.targetCount}",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Medium,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Rounded.LocalFireDepartment,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(3.dp))
          Text(
            text = "${progress.currentStreak}連続 (最長${progress.longestStreak})",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Spacer(Modifier.height(8.dp))

      LinearProgressIndicator(
        progress = { animatedFraction },
        modifier = Modifier
          .fillMaxWidth()
          .height(8.dp)
          .clip(CircleShape),
      )

      Spacer(Modifier.height(10.dp))

      // Trailing 7-day completion strip
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          progress.recent7Days.forEach { done ->
            Box(
              modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(
                  if (done) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.surfaceContainerHigh
                ),
              contentAlignment = Alignment.Center,
            ) {
              if (done) {
                Icon(
                  imageVector = Icons.Rounded.Check,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimary,
                  modifier = Modifier.size(12.dp),
                )
              }
            }
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onToggleArchive, modifier = Modifier.size(34.dp)) {
            Icon(
              imageVector = if (progress.goal.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
              contentDescription = if (progress.goal.isArchived) "復元" else "アーカイブ",
              modifier = Modifier.size(18.dp),
            )
          }
          IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
            Icon(
              imageVector = Icons.Rounded.DeleteOutline,
              contentDescription = "削除",
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }

      if (!progress.goal.isArchived) {
        Spacer(Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilledTonalButton(
            onClick = onQuickLog,
            modifier = Modifier
              .weight(1f)
              .springPressScale(),
          ) {
            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("今日を達成")
          }
          OutlinedButton(
            onClick = onDetailedLog,
            modifier = Modifier
              .weight(1f)
              .springPressScale(),
          ) {
            Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("気分も記録")
          }
        }
      }
    }
  }
}

@Composable
private fun PresetChallengesCard(
  existingTitles: Set<String>,
  onAdoptPreset: (GoalPreset) -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(modifier = Modifier.padding(12.dp)) {
      Text(
        text = "チャレンジから始める",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 4.dp),
      )
      Spacer(Modifier.height(8.dp))
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        GoalPresets.all.forEachIndexed { idx, preset ->
          val alreadyAdded = preset.title in existingTitles
          Surface(
            onClick = { if (!alreadyAdded) onAdoptPreset(preset) },
            enabled = !alreadyAdded,
            shape = groupedCardShape(
              index = idx,
              count = GoalPresets.all.size,
              outerRadius = 16.dp,
              innerRadius = 6.dp,
            ),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = ActivityIconCatalog.resolve(preset.iconKey),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Spacer(Modifier.width(12.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = preset.title,
                  style = MaterialTheme.typography.bodyLarge,
                  fontWeight = FontWeight.Medium,
                )
                Text(
                  text = "${preset.category} ・ 連動: ${preset.activityName}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Text(
                text = if (alreadyAdded) "追加済み" else "追加",
                style = MaterialTheme.typography.labelLarge,
                color = if (alreadyAdded) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateGoalDialog(
  activities: List<ActivityEntity>,
  existingGoalTitles: Set<String>,
  onDismiss: () -> Unit,
  onAdoptPreset: (GoalPreset) -> Unit,
  onCreateWithExistingActivity: (activityId: Long, title: String, repeatType: String, targetCount: Int) -> Unit,
  onCreateWithNewActivity: (activityName: String, iconKey: String, goalTitle: String, repeatType: String, targetCount: Int) -> Unit,
) {
  var isPresetTab by remember { mutableStateOf(true) }
  var useExistingActivity by remember { mutableStateOf(activities.isNotEmpty()) }
  var selectedActivityId by remember { mutableStateOf(activities.firstOrNull()?.id) }
  var newActivityName by remember { mutableStateOf("") }
  var newIconKey by remember { mutableStateOf("star") }
  var goalTitle by remember { mutableStateOf("") }
  var repeatType by remember { mutableStateOf(GoalEntity.REPEAT_DAILY) }
  var targetCount by remember { mutableIntStateOf(1) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("新しい目標") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          SegmentedButton(
            selected = isPresetTab,
            onClick = { isPresetTab = true },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
          ) { Text("チャレンジ") }
          SegmentedButton(
            selected = !isPresetTab,
            onClick = { isPresetTab = false },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
          ) { Text("カスタム作成") }
        }

        if (isPresetTab) {
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            GoalPresets.all.forEachIndexed { idx, preset ->
              val already = preset.title in existingGoalTitles
              Surface(
                onClick = { if (!already) onAdoptPreset(preset) },
                enabled = !already,
                shape = groupedCardShape(
                  index = idx,
                  count = GoalPresets.all.size,
                  outerRadius = 14.dp,
                  innerRadius = 4.dp,
                ),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = ActivityIconCatalog.resolve(preset.iconKey),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                  )
                  Spacer(Modifier.width(10.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(preset.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(preset.category, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  if (already) {
                    Text("追加済み", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                }
              }
            }
          }
        } else {
          OutlinedTextField(
            value = goalTitle,
            onValueChange = { goalTitle = it },
            label = { Text("目標タイトル（例: 毎日ストレッチ）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          Text("繰り返し", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
              GoalEntity.REPEAT_DAILY to "毎日",
              GoalEntity.REPEAT_WEEKLY_X to "週X回",
              GoalEntity.REPEAT_MONTHLY_X to "月X回",
            ).forEach { (type, label) ->
              FilterChip(
                selected = repeatType == type,
                onClick = {
                  repeatType = type
                  targetCount = when (type) {
                    GoalEntity.REPEAT_DAILY -> 1
                    GoalEntity.REPEAT_WEEKLY_X -> 3
                    else -> 10
                  }
                },
                label = { Text(label) },
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("目標回数", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(
                enabled = targetCount > 1,
                onClick = { targetCount = (targetCount - 1).coerceAtLeast(1) },
              ) { Icon(Icons.Rounded.Remove, contentDescription = "減らす") }
              Text("${targetCount}回", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              IconButton(
                enabled = targetCount < 31,
                onClick = { targetCount = (targetCount + 1).coerceAtMost(31) },
              ) { Icon(Icons.Rounded.Add, contentDescription = "増やす") }
            }
          }

          if (activities.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              FilterChip(
                selected = useExistingActivity,
                onClick = { useExistingActivity = true },
                label = { Text("既存アクティビティ") },
              )
              FilterChip(
                selected = !useExistingActivity,
                onClick = { useExistingActivity = false },
                label = { Text("新規作成") },
              )
            }
          }

          if (useExistingActivity && activities.isNotEmpty()) {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              activities.take(15).forEach { act ->
                FilterChip(
                  selected = selectedActivityId == act.id,
                  onClick = {
                    selectedActivityId = act.id
                    if (goalTitle.isBlank()) goalTitle = act.name
                  },
                  label = { Text(act.name) },
                )
              }
            }
          } else {
            OutlinedTextField(
              value = newActivityName,
              onValueChange = { newActivityName = it },
              label = { Text("新しいアクティビティ名") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              ActivityIconCatalog.options.take(12).forEach { opt ->
                val selected = opt.key == newIconKey
                Surface(
                  shape = CircleShape,
                  color = if (selected) MaterialTheme.colorScheme.primaryContainer
                  else MaterialTheme.colorScheme.surfaceContainerLow,
                  modifier = Modifier
                    .size(36.dp)
                    .clickable { newIconKey = opt.key },
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = opt.icon,
                      contentDescription = opt.label,
                      tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                      else MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      if (!isPresetTab) {
        val canSave = if (useExistingActivity) {
          selectedActivityId != null && goalTitle.isNotBlank()
        } else {
          newActivityName.isNotBlank()
        }
        TextButton(
          enabled = canSave,
          onClick = {
            if (useExistingActivity) {
              val actId = selectedActivityId ?: return@TextButton
              onCreateWithExistingActivity(actId, goalTitle.trim(), repeatType, targetCount)
            } else {
              val cleanAct = newActivityName.trim()
              onCreateWithNewActivity(
                cleanAct,
                newIconKey,
                goalTitle.trim().ifBlank { cleanAct },
                repeatType,
                targetCount,
              )
            }
          },
        ) { Text("作成") }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("閉じる") }
    },
  )
}
