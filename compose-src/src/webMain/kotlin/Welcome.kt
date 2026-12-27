package app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.painterResource
import res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val gold = Color(0xFFE8B844)
private val teal = Brush.verticalGradient(listOf(Color(0xFF0E7A78), Color(0xFF04252C)))

@Composable
fun Logo(modifier: Modifier) {
    Image(painterResource(Res.drawable.ic_sacco_logo), "SACCO", modifier.shadow(10.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)))
}

/** An empty [picture] shows the app's own logo. One of the [lines] is shown each time the app is opened. */
private class Slide(val picture: String, val title: String, val lines: List<String>)

private val slides = listOf(
    Slide("", "Grow together", listOf(
        "Small savings, made regularly, can grow into something that matters.",
        "Every strong future starts with one deliberate step.",
        "What a group builds patiently, one person rarely builds alone.",
    )),
    Slide("\uD83E\uDDFE", "Every payment has a receipt", listOf(
        "Each saving recorded here gets a receipt number you can check.",
        "Clear records protect both your money and your friendships.",
        "See when a payment was made and who recorded it.",
    )),
    Slide("\uD83D\uDC41\uFE0F", "Your savings, in your sight", listOf(
        "Check your own balance on your own phone, when you need it.",
        "Knowing where you stand is the start of planning well.",
        "Hide your figures with one tap when others are near.",
    )),
    Slide("\uD83E\uDD1D", "Responsibility is shared", listOf(
        "The chairperson does not record money. The treasurer does.",
        "Your group agrees its own rules and who approves what.",
        "Trust grows where duties are clear.",
    )),
    Slide("\uD83D\uDD10", "Your account is yours", listOf(
        "Your PIN and your approved phone protect your sign-in.",
        "Never share your PIN, not even with an official.",
        "A new phone needs approval before it can open your account.",
    )),
    Slide("\uD83C\uDFAF", "Save with a purpose", listOf(
        "School fees, a business, a home: name your goal and work towards it.",
        "Money saved with a purpose is harder to waste.",
        "Discipline today gives you choices tomorrow.",
    )),
)

@Composable
fun WelcomeScreens(onDone: () -> Unit) {
    val visit = remember { nextVisit() }
    val pager = rememberPagerState { slides.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(teal).safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDone) { Text("Skip", color = Color.White) }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
            val s = slides[page]
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (s.picture.isEmpty()) Logo(Modifier.size(180.dp))
                else Box(
                    Modifier.size(180.dp).clip(CircleShape).background(Color(0x33FFFFFF)).border(BorderStroke(3.dp, gold), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(s.picture, fontSize = 80.sp) }
                Text(s.title, color = gold, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(s.lines[(visit + page) % s.lines.size], color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(slides.size) { Box(Modifier.size(10.dp).clip(CircleShape).background(if (it == pager.currentPage) gold else Color(0x66FFFFFF))) }
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { if (pager.currentPage == slides.lastIndex) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
            colors = ButtonDefaults.buttonColors(containerColor = gold, contentColor = Color(0xFF04252C)),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (pager.currentPage == slides.lastIndex) "Get started" else "Next") }
    }
}
