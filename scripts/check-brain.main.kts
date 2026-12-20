import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.system.exitProcess

// Usage: kotlin scripts/check-brain.main.kts brain

val frontmatter = Regex("""\A---\n(.*?)\n---\n""", RegexOption.DOT_MATCHES_ALL)
val type = Regex("""(?m)^type: \S""")
val title = Regex("""(?m)^title: \S""")
val link = Regex("""\]\(\s*(?:<([^>\n]+)>|([^)\s]+))(?:\s+"[^"\n]*")?\s*\)""")

fun read(doc: Path): String = doc.readText().replace("\r\n", "\n")

fun hasTypeAndTitle(doc: String): Boolean {
  val header = frontmatter.find(doc)?.groupValues?.get(1) ?: return false
  return type.containsMatchIn(header) && title.containsMatchIn(header)
}

fun resolve(doc: Path, root: Path, target: String): Path {
  val encoded = target.replaceFirst(Regex("#.*"), "").replace("+", "%2B")
  val path = URLDecoder.decode(encoded, Charsets.UTF_8)
  val base = if (path.startsWith("/")) root.resolve(path.drop(1)) else doc.resolveSibling(path)
  return base.normalize()
}

fun relativeLinks(doc: Path, root: Path): List<Path> =
    link
        .findAll(read(doc))
        .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        .filterNot { it.contains("://") || it.startsWith("mailto:") || it.startsWith("#") }
        .map { resolve(doc, root, it) }
        .toList()

val brain = Path.of(args.firstOrNull() ?: "brain").toAbsolutePath().normalize()
val root = brain.parent
val index = brain.resolve("index.md")
val reserved = setOf(index, brain.resolve("log.md"))
val docs =
    Files.walk(brain).use { files ->
      files
          .filter { it.isRegularFile() && it.toString().endsWith(".md") }
          .map { it.normalize() }
          .sorted()
          .toList()
    }

val problems = mutableListOf<String>()
if (!Files.isRegularFile(index)) problems += "$index: missing"
for (doc in docs) {
  if (doc !in reserved && !hasTypeAndTitle(read(doc))) {
    problems += "$doc: no frontmatter with a type and a title"
  }
  relativeLinks(doc, root)
      .filterNot { Files.exists(it) }
      .forEach { problems += "$doc: broken link to $it" }
}
val listed = if (Files.isRegularFile(index)) relativeLinks(index, root).toSet() else emptySet()
docs.filter { it != index && it !in listed }.forEach { problems += "$index: does not list $it" }

problems.forEach(::println)
exitProcess(if (problems.isEmpty()) 0 else 1)
