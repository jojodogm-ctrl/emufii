package eu.emufii.app.artwork

import android.content.Context
import android.util.LruCache
import eu.emufii.app.library.Console
import eu.emufii.app.library.dumpTitleKey
import org.json.JSONArray
import java.io.FileNotFoundException

internal class JingleTitleIndex private constructor(
    private val byId: Map<String, List<String>>,
    private val byName: Map<String, List<String>>,
) {
    fun titles(ids: List<String>, names: List<String>): List<String> =
        ids.firstNotNullOfOrNull(byId::get)
            ?: names.firstNotNullOfOrNull { byName[dumpTitleKey(it)] }
            ?: emptyList()

    companion object {
        private val cache by lazy { LruCache<Console, JingleTitleIndex>(3) }
        private val empty = JingleTitleIndex(emptyMap(), emptyMap())

        fun forConsole(context: Context, console: Console): JingleTitleIndex = synchronized(cache) {
            cache.get(console) ?: run {
                val path = "physical-media/jingle-titles/${physicalConsole(console)}.jsonl"
                val index = try {
                    context.assets.open(path).bufferedReader().useLines(::read)
                } catch (_: FileNotFoundException) {
                    empty
                }
                cache.put(console, index)
                index
            }
        }

        internal fun read(lines: Sequence<String>): JingleTitleIndex {
            val byId = HashMap<String, List<String>>()
            val byName = HashMap<String, List<String>>()
            val ambiguous = HashSet<String>()
            for (line in lines) {
                val row = JSONArray(line)
                val names = row.getJSONArray(1)
                val titles = List(names.length()) { names.getString(it) }
                val ids = row.getJSONArray(0)
                for (i in 0 until ids.length()) byId[ids.getString(i)] = titles
                for (title in titles) {
                    val key = dumpTitleKey(title)
                    if (key.isEmpty() || key in ambiguous) continue
                    val previous = byName.putIfAbsent(key, titles)
                    if (previous != null && previous != titles) {
                        byName.remove(key)
                        ambiguous += key
                    }
                }
            }
            return JingleTitleIndex(byId, byName)
        }
    }
}
