package io.github.haukist.moodyou.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.HotTub
import androidx.compose.material.icons.rounded.LocalDining
import androidx.compose.material.icons.rounded.MoodBad
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Weekend
import androidx.compose.material.icons.rounded.Work
import androidx.compose.ui.graphics.vector.ImageVector

data class ActivityIconOption(
  val key: String,
  val label: String,
  val icon: ImageVector,
)

object ActivityIconCatalog {
  val options: List<ActivityIconOption> = listOf(
    ActivityIconOption("fitness", "運動", Icons.Rounded.FitnessCenter),
    ActivityIconOption("walk", "散歩", Icons.AutoMirrored.Rounded.DirectionsWalk),
    ActivityIconOption("run", "ランニング", Icons.AutoMirrored.Rounded.DirectionsRun),
    ActivityIconOption("sleep", "睡眠", Icons.Rounded.Bedtime),
    ActivityIconOption("meditation", "瞑想", Icons.Rounded.SelfImprovement),
    ActivityIconOption("bath", "入浴", Icons.Rounded.HotTub),
    ActivityIconOption("happy", "うれしい", Icons.Rounded.SentimentVerySatisfied),
    ActivityIconOption("calm", "穏やか", Icons.Rounded.Spa),
    ActivityIconOption("focus", "集中", Icons.Rounded.CenterFocusStrong),
    ActivityIconOption("tired", "疲れ", Icons.Rounded.Bolt),
    ActivityIconOption("anxious", "不安", Icons.Rounded.MoodBad),
    ActivityIconOption("book", "読書", Icons.AutoMirrored.Rounded.MenuBook),
    ActivityIconOption("movie", "映画", Icons.Rounded.Movie),
    ActivityIconOption("game", "ゲーム", Icons.Rounded.SportsEsports),
    ActivityIconOption("music", "音楽", Icons.Rounded.MusicNote),
    ActivityIconOption("relax", "リラックス", Icons.Rounded.Weekend),
    ActivityIconOption("cook", "自炊", Icons.Rounded.LocalDining),
    ActivityIconOption("restaurant", "外食", Icons.Rounded.Restaurant),
    ActivityIconOption("coffee", "カフェ", Icons.Rounded.Coffee),
    ActivityIconOption("healthy_food", "健康食", Icons.Rounded.Eco),
    ActivityIconOption("family", "家族", Icons.Rounded.FamilyRestroom),
    ActivityIconOption("friends", "友達", Icons.Rounded.Groups),
    ActivityIconOption("heart", "恋愛", Icons.Rounded.Favorite),
    ActivityIconOption("call", "通話", Icons.Rounded.Call),
    ActivityIconOption("work", "仕事", Icons.Rounded.Work),
    ActivityIconOption("study", "勉強", Icons.Rounded.AutoStories),
    ActivityIconOption("clean", "掃除", Icons.Rounded.CleaningServices),
    ActivityIconOption("shop", "買い物", Icons.Rounded.ShoppingBag),
    ActivityIconOption("outdoor", "外出", Icons.Rounded.Park),
    ActivityIconOption("sunny", "晴れ", Icons.Rounded.WbSunny),
    ActivityIconOption("satisfied", "満足", Icons.Rounded.SentimentSatisfied),
    ActivityIconOption("cake", "誕生日", Icons.Rounded.Cake),
    ActivityIconOption("flight", "旅行", Icons.Rounded.Flight),
    ActivityIconOption("home", "住まい", Icons.Rounded.Home),
    ActivityIconOption("school", "学業", Icons.Rounded.School),
    ActivityIconOption("star", "特別", Icons.Rounded.Star),
  )

  private val byKey = options.associateBy { it.key }

  fun resolve(key: String): ImageVector = when (key) {
    "group" -> Icons.Rounded.Groups
    else -> byKey[key]?.icon ?: Icons.Rounded.Star
  }
}
