package eu.emufii.app.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.sky.ProvideSkyLayout
import eu.emufii.app.ui.sky.SkyButton
import eu.emufii.app.ui.sky.SkyButtonKind
import eu.emufii.app.ui.theme.EmufiiTheme

/** Without [onBack], the question stays until one of its [answers] is chosen. */
internal class Question(
    val title: String,
    val text: String,
    val answers: List<Answer>,
    val onBack: (() -> Unit)? = null,
) {
    class Answer(val label: String, val kind: SkyButtonKind = SkyButtonKind.Ghost, val run: () -> Unit)
}

/** The launcher's dialog for an Activity made of views: [view] lies over it, empty between two questions. */
internal class QuestionHost(activity: ComponentActivity) {
    private var asked by mutableStateOf<Question?>(null)

    val view = ComposeView(activity).apply {
        setContent {
            val theme by remember { SettingsStore.get(activity).theme }.collectAsStateWithLifecycle()
            EmufiiTheme(darkTheme = theme.isDark(isSystemInDarkTheme()), oled = theme.isOled) {
                Leaving(asked) { question ->
                    ProvideSkyLayout {
                        PadDialog(
                            title = question.title,
                            onDismiss = { question.onBack?.let { answer(question, it) } },
                            dismissOnOutside = false,
                            actions = {
                                question.answers.forEach {
                                    SkyButton(it.label, { answer(question, it.run) }, kind = it.kind,
                                        preferred = it === question.answers.last())
                                }
                            },
                        ) {
                            Column(Modifier.verticalScroll(rememberScrollState())) { PadDialogText(question.text) }
                        }
                    }
                }
            }
        }
    }

    fun ask(question: Question) {
        asked = question
    }

    fun clear() {
        asked = null
    }

    private fun answer(question: Question, run: () -> Unit) {
        if (asked !== question) return
        asked = null
        run()
    }
}
