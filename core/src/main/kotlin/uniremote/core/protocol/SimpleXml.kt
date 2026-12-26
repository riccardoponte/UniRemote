package uniremote.core.protocol

/** Nodo XML minimale (solo elementi, attributi e testo). */
class XmlNode(
    val name: String,
    val attributes: Map<String, String>,
    val children: List<XmlNode>,
    val text: String,
) {
    val localName: String get() = name.substringAfterLast(':')

    fun child(local: String): XmlNode? = children.firstOrNull { it.localName.equals(local, ignoreCase = true) }

    fun childText(local: String): String? = child(local)?.text?.trim()?.takeIf { it.isNotEmpty() }

    fun descendantsText(local: String): String? = findAll(local).firstOrNull()?.text?.trim()?.takeIf { it.isNotEmpty() }

    fun findAll(local: String): List<XmlNode> {
        val out = ArrayList<XmlNode>()
        fun walk(node: XmlNode) {
            for (c in node.children) {
                if (c.localName.equals(local, ignoreCase = true)) out.add(c)
                walk(c)
            }
        }
        walk(this)
        return out
    }
}

/**
 * Parser XML tollerante e senza dipendenze: non risolve DTD né entità esterne
 * (nessun rischio XXE), ignora dichiarazioni, commenti e DOCTYPE.
 */
object SimpleXml {
    fun parse(xml: String): XmlNode? {
        val root = Builder()
        var i = 0
        val n = xml.length
        while (i < n) {
            val lt = xml.indexOf('<', i)
            if (lt < 0) {
                root.addText(decodeEntities(xml.substring(i)))
                break
            }
            if (lt > i) root.addText(decodeEntities(xml.substring(i, lt)))
            when {
                xml.startsWith("<!--", lt) -> {
                    val end = xml.indexOf("-->", lt + 4)
                    i = if (end < 0) n else end + 3
                }
                xml.startsWith("<![CDATA[", lt) -> {
                    val end = xml.indexOf("]]>", lt + 9)
                    if (end < 0) break
                    root.addText(xml.substring(lt + 9, end))
                    i = end + 3
                }
                xml.startsWith("<?", lt) -> {
                    val end = xml.indexOf("?>", lt + 2)
                    i = if (end < 0) n else end + 2
                }
                xml.startsWith("<!", lt) -> {
                    // DOCTYPE o altro: saltato senza risolvere nulla
                    val end = xml.indexOf('>', lt + 2)
                    i = if (end < 0) n else end + 1
                }
                xml.startsWith("</", lt) -> {
                    val end = xml.indexOf('>', lt + 2)
                    if (end < 0) break
                    root.endTag(xml.substring(lt + 2, end).trim())
                    i = end + 1
                }
                else -> {
                    val end = findTagEnd(xml, lt + 1)
                    if (end < 0) break
                    val raw = xml.substring(lt + 1, end).trim()
                    if (raw.endsWith("/")) {
                        root.startTag(raw.dropLast(1).trim(), selfClosing = true)
                    } else {
                        root.startTag(raw, selfClosing = false)
                    }
                    i = end + 1
                }
            }
        }
        return root.finish()
    }

    /** Trova il '>' di chiusura del tag rispettando le virgolette degli attributi. */
    private fun findTagEnd(xml: String, from: Int): Int {
        var quote: Char? = null
        var i = from
        while (i < xml.length) {
            val c = xml[i]
            if (quote != null) {
                if (c == quote) quote = null
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '>') {
                return i
            }
            i++
        }
        return -1
    }

    fun escape(text: String): String = buildString(text.length) {
        for (c in text) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(c)
        }
    }

    private fun decodeEntities(text: String): String {
        if ('&' !in text) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '&') {
                val semi = text.indexOf(';', i + 1)
                if (semi in (i + 2)..(i + 10)) {
                    val entity = text.substring(i + 1, semi)
                    val decoded: String? = when {
                        entity == "amp" -> "&"
                        entity == "lt" -> "<"
                        entity == "gt" -> ">"
                        entity == "quot" -> "\""
                        entity == "apos" -> "'"
                        entity.startsWith("#x") || entity.startsWith("#X") -> entity.drop(2).toIntOrNull(16)?.let { code -> String(Character.toChars(code)) }
                        entity.startsWith("#") -> entity.drop(1).toIntOrNull()?.let { code -> String(Character.toChars(code)) }
                        else -> null
                    }
                    if (decoded != null) {
                        sb.append(decoded)
                        i = semi + 1
                        continue
                    }
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private class Builder {
        private class Frame(val name: String, val attributes: Map<String, String>, val children: MutableList<XmlNode> = ArrayList()) {
            val text = StringBuilder()
        }

        private val stack = ArrayDeque<Frame>()
        private var root: XmlNode? = null

        fun addText(text: String) {
            if (stack.isNotEmpty()) stack.last().text.append(text)
        }

        fun startTag(content: String, selfClosing: Boolean) {
            val nameEnd = content.indexOfFirst { it.isWhitespace() }.let { if (it < 0) content.length else it }
            val name = content.substring(0, nameEnd)
            val attrs = parseAttributes(content.substring(nameEnd))
            val frame = Frame(name, attrs)
            if (stack.isEmpty()) {
                if (root == null) {
                    if (selfClosing) root = XmlNode(name, attrs, emptyList(), "") else stack.addLast(frame)
                }
            } else {
                if (selfClosing) stack.last().children.add(XmlNode(name, attrs, emptyList(), "")) else stack.addLast(frame)
            }
        }

        fun endTag(name: String) {
            if (stack.isEmpty()) return
            // Tollera tag non bilanciati: chiude fino al primo nome corrispondente
            val index = stack.indexOfLast { it.name.equals(name, ignoreCase = true) }
            if (index < 0) return
            while (stack.size > index) {
                val frame = stack.removeLast()
                val node = XmlNode(frame.name, frame.attributes, frame.children.toList(), frame.text.toString().trim())
                if (stack.isEmpty()) root = node else stack.last().children.add(node)
            }
        }

        fun finish(): XmlNode? {
            while (stack.isNotEmpty()) {
                val frame = stack.removeLast()
                val node = XmlNode(frame.name, frame.attributes, frame.children.toList(), frame.text.toString().trim())
                if (stack.isEmpty()) root = node else stack.last().children.add(node)
            }
            return root
        }

        private fun parseAttributes(source: String): Map<String, String> {
            if (source.isBlank()) return emptyMap()
            val attrs = LinkedHashMap<String, String>()
            var i = 0
            val s = source.trim()
            while (i < s.length) {
                val eq = s.indexOf('=', i)
                if (eq < 0) break
                val key = s.substring(i, eq).trim()
                var j = eq + 1
                while (j < s.length && s[j].isWhitespace()) j++
                if (j >= s.length) break
                val quote = s[j]
                val value: String
                if (quote == '"' || quote == '\'') {
                    val end = s.indexOf(quote, j + 1)
                    if (end < 0) break
                    value = s.substring(j + 1, end)
                    i = end + 1
                } else {
                    val end = s.indexOfFirstFrom(j) { it.isWhitespace() }.let { if (it < 0) s.length else it }
                    value = s.substring(j, end)
                    i = end
                }
                attrs[key] = decodeEntities(value)
            }
            return attrs
        }

        private fun String.indexOfFirstFrom(start: Int, predicate: (Char) -> Boolean): Int {
            for (k in start until length) if (predicate(this[k])) return k
            return -1
        }
    }
}
