package io.github.haukist.moodyou.ui.screens.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.widget.GoalsWidgetReceiver
import io.github.haukist.moodyou.widget.MilestoneWidgetReceiver
import io.github.haukist.moodyou.widget.MoodChartWidgetReceiver
import io.github.haukist.moodyou.widget.QuickMoodWidgetReceiver

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetsScreen(
  widgetQuickLogInstant: Boolean,
  onQuickLogInstantChange: (Boolean) -> Unit,
  onShowMessage: (String) -> Unit,
  onBack: () -> Unit,
) {
  val context = LocalContext.current

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("ホーム画面ウィジェット", fontWeight = FontWeight.Bold) },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item(key = "widget_behavior_card") {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "クイック気分ウィジェットを1タップ即時記録",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = if (widgetQuickLogInstant) {
                  "現在: アプリを開かずにタップ直後その場で保存"
                } else {
                  "現在: 選択した気分を入力済みにしてエディタを起動"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
              checked = widgetQuickLogInstant,
              onCheckedChange = onQuickLogInstantChange,
            )
          }
        }
      }

      item(key = "widget_quick_mood") {
        WidgetShowcaseCard(
          icon = Icons.Rounded.Mood,
          title = "クイック気分入力 (4×1)",
          description = "5段階の気分アイコンを並べて、ホーム画面から素早く気分を記録します。",
          onPinClick = {
            pinAppWidget(context, QuickMoodWidgetReceiver::class.java, "クイック気分入力", onShowMessage)
          },
        )
      }

      item(key = "widget_mood_chart") {
        WidgetShowcaseCard(
          icon = Icons.Rounded.BarChart,
          title = "今月の気分ミニグラフ (3×2)",
          description = "連続記録日数と直近14日間の気分グラフを表示。タップで統計画面へ移動します。",
          onPinClick = {
            pinAppWidget(context, MoodChartWidgetReceiver::class.java, "気分ミニグラフ", onShowMessage)
          },
        )
      }

      item(key = "widget_goals") {
        WidgetShowcaseCard(
          icon = Icons.Rounded.Flag,
          title = "今日の目標・習慣 (3×2)",
          description = "進行中の目標進捗を表示し、ウィジェット上からワンタップで達成記録できます。",
          onPinClick = {
            pinAppWidget(context, GoalsWidgetReceiver::class.java, "今日の目標", onShowMessage)
          },
        )
      }

      item(key = "widget_milestones") {
        WidgetShowcaseCard(
          icon = Icons.Rounded.Event,
          title = "大切な日カウントダウン (2×2)",
          description = "次に訪れる誕生日・記念日・旅行などの大切な日までの日数を表示します。",
          onPinClick = {
            pinAppWidget(context, MilestoneWidgetReceiver::class.java, "大切な日カウントダウン", onShowMessage)
          },
        )
      }
    }
  }
}

@Composable
private fun WidgetShowcaseCard(
  icon: ImageVector,
  title: String,
  description: String,
  onPinClick: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      }
      Text(
        text = description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      FilledTonalButton(
        onClick = onPinClick,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Icon(Icons.Rounded.Add, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("ホーム画面に追加")
      }
    }
  }
}

private fun pinAppWidget(
  context: Context,
  receiverClass: Class<*>,
  label: String,
  onShowMessage: (String) -> Unit,
) {
  val manager = AppWidgetManager.getInstance(context)
  if (!manager.isRequestPinAppWidgetSupported) {
    onShowMessage("お使いのホームアプリはピン留めリクエストに対応していません。ホーム画面の長押しから追加してください。")
    return
  }
  val provider = ComponentName(context, receiverClass)
  val launched = manager.requestPinAppWidget(provider, null, null)
  if (!launched) {
    onShowMessage("「$label」の追加ダイアログを開けませんでした")
  }
}
