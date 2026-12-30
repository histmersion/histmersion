package com.histmersion

import kernel.Newtype
import kernel.boundary.cli.NewtypeCli.spelled

package cli {

  import util.storage.{Content, Files, Key, Location, Root}

  import io.github.iltotore.iron.constraint.any.Pure

  object PluginProjects:
    def installed(configured: String, home: String, mac: Boolean, executable: Option[Root]): String =
      val stated = configured.trim
      if stated.nonEmpty then if stated == "~" || stated.startsWith("~/") then home + stated.drop(1) else stated
      else
        executable
          .map(_.parent.parent)
          .filter(root => Files.existing(Location.Scratch, root / Key("maven")).isRight)
          .map(_.spelled)
          .getOrElse(if mac then s"$home/Applications/Histmersion" else s"$home/.local/opt/histmersion")

    def templatesBundled(loader: ClassLoader): Boolean =
      Files.bundled(Location.Scratch, loader, Key("plugin-templates")).flatMap(_.read(Key("kinds.tsv"))).isRight

    def selected(arguments: Vector[String]): Boolean =
      arguments.take(2) match
        case Vector("plugin", "new" | "repo" | "kinds" | "api-jar") => true
        case _                                                      => false

    def run(arguments: Vector[String], install: String, home: String, loader: ClassLoader): Either[String, String] =
      for
        templates <- Files
          .bundled(Location.Scratch, loader, Key("plugin-templates"))
          .left
          .map(_ => "missing plugin templates")
        answer <- arguments.drop(1).toList match
          case "kinds" :: Nil =>
            templates
              .read(Key("kinds.tsv"))
              .left
              .map(_ => "missing plugin kinds")
              .map(
                _.text.linesIterator.map(_.takeWhile(_ != '\t')).mkString("", "\n", "\n")
              )
          case "api-jar" :: Nil                => apiJar(templates, install = install, suffix = ".jar")
          case "api-jar" :: "--sources" :: Nil => apiJar(templates, install = install, suffix = "-sources.jar")
          case "repo" :: Nil                   => Right(s"$install/maven\n")
          case "repo" :: "--m2" :: Nil         => copied(install = install, destination = s"$home/.m2/repository")
          case "new" :: id :: rest             =>
            options(rest, Map.empty).flatMap { options =>
              val kind = options.getOrElse("kind", "source-fetcher")
              val directory = options.getOrElse("dir", id)
              val pkg = options.getOrElse("package", id.replace("-", ""))
              generated(templates, id = id, kind = kind, pkg = pkg).flatMap { files =>
                for
                  root <- Root.lift.parsed(Raw.of(directory)).left.map(_ => "invalid project directory")
                  _ <- Either.cond(
                    Files.existing(Location.Scratch, root).isLeft,
                    (),
                    "project directory already exists"
                  )
                  _ <- copied(install = install, destination = s"$home/.m2/repository")
                  destination <- Files.mount(Location.Scratch, root).left.map(_ => "cannot create project directory")
                  _ <- files.foldLeft[Either[String, Unit]](Right(())) { case (written, (path, text)) =>
                    written.flatMap(_ =>
                      parsed(path).flatMap(key =>
                        destination.write(key, Content.utf8(text)).left.map(_ => s"cannot write $path")
                      )
                    )
                  }
                yield s"Created $kind plugin $id in $directory\n"
              }
            }
          case _ =>
            Left(
              "usage: plugin kinds | plugin repo [--m2] | plugin api-jar [--sources] | " +
                "plugin new <id> [--kind kind] [--dir directory] [--package package]"
            )
      yield answer

    private def apiJar(templates: Files, install: String, suffix: String): Either[String, String] =
      for
        versions <- templates.read(Key("build.txt")).left.map(_ => "missing plugin build versions")
        version <- versions.text.linesIterator.toVector.lift(1).toRight("missing API version")
      yield
        val artifact = "histmersion-plugin-api_3"
        s"$install/maven/com/histmersion/$artifact/$version/$artifact-$version$suffix\n"

    def generated(templates: Files, id: String, kind: String, pkg: String): Either[String, Vector[(String, String)]] =
      for
        _ <- Either.cond(id.matches("[a-z][a-z0-9]*(?:-[a-z0-9]+)*"), (), "invalid plugin id")
        _ <- Either.cond(pkg.matches("[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)*"), (), "invalid Scala package")
        table <- templates.read(Key("kinds.tsv")).left.map(_ => "missing plugin kinds")
        row <- table.text.linesIterator
          .map(_.split('\t').toVector)
          .find(_.headOption.contains(kind))
          .toRight("unknown plugin kind")
        registry <- row.lift(1).toRight("invalid plugin kind registry")
        grant <- row.lift(2).toRight("invalid plugin kind grant")
        versions <- templates.read(Key("build.txt")).left.map(_ => "missing plugin build versions")
        scala <- versions.text.linesIterator.toVector.lift(0).toRight("missing Scala version")
        version <- versions.text.linesIterator.toVector.lift(1).toRight("missing API version")
        munit <- versions.text.linesIterator.toVector.lift(2).toRight("missing MUnit version")
        project <- templates.read(Key("project.template")).left.map(_ => "missing project template")
        plugin <- templates.read(Key("plugin.template")).left.map(_ => "missing plugin template")
        sourceKey <- parsed(s"$kind.template")
        source <- templates.read(sourceKey).left.map(_ => "missing kind template")
        test <- templates.read(Key("test.template")).left.map(_ => "missing test template")
      yield
        val name = id.split('-').toVector.map(_.capitalize).mkString
        val pluginClass = if name.endsWith("Plugin") then name else s"${name}Plugin"
        val replacements = Vector(
          "@id@" -> id,
          "@registry@" -> registry,
          "@package@" -> pkg,
          "@scala@" -> scala,
          "@version@" -> version,
          "@munit@" -> munit,
          "@pluginClass@" -> pluginClass,
          "@contributionClass@" -> s"${name}Contribution"
        )
        def filled(text: String): String = replacements.foldLeft(text) { case (text, (key, value)) =>
          text.replace(key, value)
        }
        Vector(
          "project.scala" -> filled(project.text),
          s"$name.scala" -> filled(plugin.text + source.text),
          "Example.test.scala" -> filled(test.text),
          "resources/META-INF/services/com.histmersion.plugin.api.Plugin" -> s"$pkg.$pluginClass\n",
          s"resources/META-INF/histmersion/plugins/$id.conf" -> "enabled = false\n",
          s"resources/META-INF/histmersion/grants/$id.conf" -> s"registries = [\"$grant\"]\n",
          s"resources/META-INF/native-image/$pkg/$id/reachability-metadata.json" -> "{}\n",
          ".gitignore" -> "repo/\n.scala-build/\n.bsp/\ntarget/\n",
          "README.md" -> (s"# $id\n\nRun `histmersion plugin repo --m2`, then `scala-cli --power test . --server=false`.\n" +
            "Publish with `scala-cli --power publish . --server=false --publish-repository repo`.\n" +
            "The API and platform are compile-only; the testkit is used only by tests.\n" +
            "Main sources use safe mode, capture checking, separation checking and explicit nulls.\n" +
            "Change the contribution to answer your own data. Keep world access within the granted context.\n")
        )

    private def options(rest: List[String], found: Map[String, String]): Either[String, Map[String, String]] =
      rest match
        case Nil => Right(found)
        case flag :: value :: tail
            if Set("--kind", "--dir", "--package").contains(flag) && !found.contains(flag.drop(2)) =>
          options(tail, found.updated(flag.drop(2), value))
        case _ => Left("unknown, repeated or incomplete plugin option")

    private def copied(install: String, destination: String): Either[String, String] =
      for
        sourceRoot <- Root.lift.parsed(Raw.of(s"$install/maven")).left.map(_ => "invalid repository path")
        source <- Files.existing(Location.Scratch, sourceRoot).left.map(_ => "no installed Maven repository")
        targetRoot <- Root.lift.parsed(Raw.of(destination)).left.map(_ => "invalid Maven destination")
        target <- Files.mount(Location.Scratch, targetRoot).left.map(_ => "cannot create Maven destination")
        _ <- copyTree(source = source, destination = target, Key.Root)
      yield s"Installed Maven repository into $destination\n"

    private def copyTree(source: Files, destination: Files, prefix: Key): Either[String, Unit] =
      source.list(prefix).left.map(_ => "cannot list installed Maven repository").flatMap { children =>
        children.foldLeft[Either[String, Unit]](Right(())) { (copied, key) =>
          copied.flatMap { _ =>
            if source.plain(key) then
              source
                .read(key)
                .left
                .map(_ => "cannot read installed artifact")
                .flatMap(content =>
                  if destination.read(key).exists(_.sameAs(content)) then Right(())
                  else destination.write(key, content).left.map(_ => "cannot install Maven artifact")
                )
            else copyTree(source = source, destination = destination, key)
          }
        }
      }

    private def parsed(text: String): Either[String, Key] =
      Key.lift.parsed(Raw.of(text)).left.map(_ => "invalid template path")

    private type Raw = Raw.T
    private object Raw extends Newtype[String, Pure]:
      def of(text: String): Raw = carry(text)
}
