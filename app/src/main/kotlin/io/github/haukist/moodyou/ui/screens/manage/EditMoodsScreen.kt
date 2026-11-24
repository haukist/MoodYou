package io.github.haukist.moodyou.ui.screens.manage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.ui.components.MoodBadge
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditMoodsScreen(
  moods: List<MoodEntity>,
  onAddMood: (groupId: Int, name: String) -> Unit,
  onRenameMood: (MoodEntity, String) -> Unit,
  onSetArchived: (Long, Boolean) -> Unit,
  onBack: () -> Unit,
) {
  val palette = LocalMoodPalette.current
  var showAddDialog by remember { mutableStateOf(false) }
  var editingMood by remember { mutableStateOf<MoodEntity?>(null) }

  val tierNames = mapOf(
    5 to "レベル5（最高）",
    4 to "レベル4（良い）",
    3 to "レベル3（普通）",
    2 to "レベル2（悪い）",
    1 to "レベル1（最悪）",
  )

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("気分を編集", fontWeight = FontWeight.Bold) },
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { showAddDialog = true },
        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
        text = { Text("カスタム気分を追加") },
        modifier = Modifier.springPressScale(),
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      for (tier in 5 downTo 1) {
        val tierMoods = moods.filter { it.groupId == tier }
        val activeCountInTier = tierMoods.count { !it.isArchived }
        item(key = "tier_$tier") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            ) {
              Text(
                text = tierNames[tier] ?: "レベル$tier",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.colorForLevel(tier),
                modifier = Modifier.padding(horizontal = 4.dp),
              )
              Spacer(Modifier.height(8.dp))
              Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                tierMoods.forEachIndexed { idx, mood ->
                  val canArchive = mood.isArchived || activeCountInTier > 1
                  Surface(
                    shape = groupedCardShape(
                      index = idx,
                      count = tierMoods.size,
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
                    MoodBadge(
                      moodLevel = mood.groupId,
                      size = 38.dp,
                      selected = !mood.isArchived,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = mood.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (mood.isArchived) {
                          MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                          MaterialTheme.colorScheme.onSurface
                        },
                      )
                      if (mood.isArchived) {
                        Text(
                          text = "アーカイブ済み（過去の記録には残ります）",
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                    IconButton(onClick = { editingMood = mood }) {
                      Icon(Icons.Rounded.Edit, contentDescription = "名前を変更")
                    }
                    IconButton(
                      enabled = canArchive,
                      onClick = { onSetArchived(mood.id, !mood.isArchived) },
                    ) {
                      Icon(
                        imageVector = if (mood.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                        contentDescription = if (mood.isArchived) "復元" else "アーカイブ",
                        tint = if (canArchive) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                      )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showAddDialog) {
    var name by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableIntStateOf(4) }
    AlertDialog(
      onDismissRequest = { showAddDialog = false },
      title = { Text("カスタム気分を追加") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            text = "所属する気分レベルを選択",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            for (tier in 5 downTo 1) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                  .clip(CircleShape)
                  .clickable { selectedGroup = tier }
                  .padding(4.dp),
              ) {
                MoodBadge(
                  moodLevel = tier,
                  size = 38.dp,
                  selected = selectedGroup == tier,
                )
              }
            }
          }
          OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("気分の名前（例：ワクワク、穏やか）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        TextButton(
          enabled = name.isNotBlank(),
          onClick = {
            onAddMood(selectedGroup, name)
            showAddDialog = false
          },
        ) { Text("追加") }
      },
      dismissButton = {
        TextButton(onClick = { showAddDialog = false }) { Text("キャンセル") }
      },
    )
  }

  editingMood?.let { mood ->
    var name by remember(mood) { mutableStateOf(mood.name) }
    AlertDialog(
      onDismissRequest = { editingMood = null },
      title = { Text("気分の名前を変更") },
      text = {
        Column {
          Spacer(Modifier.height(4.dp))
          OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("気分の名前") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        TextButton(
          enabled = name.isNotBlank(),
          onClick = {
            onRenameMood(mood, name)
            editingMood = null
          },
        ) { Text("保存") }
      },
      dismissButton = {
        TextButton(onClick = { editingMood = null }) { Text("キャンセル") }
      },
    )
  }
}
