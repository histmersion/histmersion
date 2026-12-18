package histmersion.enforcement

import sbt.*
import sbt.Keys.*

object AgentDefinitionIndex {
  val location: String = "agents"

  def definitions(root: File): Seq[(File, String)] = {
    val agents = ((root / "agents") * "*.md").get().map(file => file -> file.getName)
    val shared = ((root / "agents" / "_shared") * "*.md").get().map(file => file -> s"_shared/${file.getName}") :+
      ((root / "docs" / "writing-guide.md") -> "_shared/writing-guide.md")
    val skills = ((root / "skills") * "*")
      .get()
      .map(directory => (directory / "SKILL.md") -> s"skills/${directory.getName}/SKILL.md")
    (agents ++ shared ++ skills).filter { case (file, _) => file.isFile }.sortBy { case (_, path) => path }
  }

  val settings: Seq[Setting[?]] = Seq(
    Compile / resourceGenerators += Def.task {
      Def.uncached {
        val out = (Compile / resourceManaged).value / location
        val found = definitions((ThisBuild / baseDirectory).value)
        val copied = found.map { case (source, path) => source -> (out / path) }
        val stale =
          (out ** "*.md").get().filterNot(file => copied.exists { case (_, destination) => destination == file })
        IO.delete(stale)
        copied.foreach { case (source, destination) =>
          if !destination.exists() || IO.read(destination) != IO.read(source) then IO.copyFile(source, destination)
        }
        val index = out / "index.txt"
        IO.write(index, found.map { case (_, path) => path }.mkString("", "\n", "\n"))
        index +: copied.map { case (_, destination) => destination }
      }
    }.taskValue
  )
}
