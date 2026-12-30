package com.histmersion

import kernel.Newtype
import kernel.boundary.cli.NewtypeCli.spelled

package cli {

  import util.console.Console
  import util.process.{Argument, ExitCode, Processes, Run, Service, Streamed, Tool}
  import util.storage.{Content, Directory, Files, Key, Location, Root}

  import io.github.iltotore.iron.constraint.any.Pure

  import java.security.MessageDigest
  import java.time.Duration
  import java.util.Locale

  final class PluginInstall(plugins: Files, tools: PluginInstall.Tools)(using console: Console):
    import PluginInstall.*

    def run(command: Command): Either[Failure, String] = command match
      case Command.Add(source, yes, rebuild, repositories) =>
        for
          added <- add(source, yes = yes, repositories = repositories)
          relinked <- if rebuild then passed(Vector.empty) else Right("")
        yield added + relinked
      case Command.Remove(what, rebuild) =>
        for
          removed <- remove(what).refusing
          relinked <- if rebuild then passed(Vector.empty) else Right("")
        yield removed + relinked
      case Command.Listing         => listing.refusing
      case Command.Status          => passed(Vector("--status"))
      case Command.Rebuild(flags)  => passed(flags)
      case Command.Rollback(flags) => passed("--rollback" +: flags)

    private def add(source: String, yes: Boolean, repositories: Vector[String]): Either[Failure, String] =
      for
        staged <- Origin
          .of(source)
          .flatMap(origin => cleared.flatMap(_ => stagingFolder).flatMap(_ => stage(origin, repositories)))
          .refusing
        jarPath = plugins.path(staging / staged.jar).spelled
        arguments = Vector("--describe") ++ repositories.flatMap(r => Vector("--repo", r)) :+ jarPath
        answered <- tools.relink(arguments, echo = false).refusing
        _ <- Either.cond(answered.exit == 0, (), Failure(answered.exit, refusal(answered)))
        installed <- installing(staged, Described.of(answered.lines), yes).refusing
      yield installed

    private def installing(staged: Staged, described: Described, yes: Boolean): Either[String, String] =
      val jar = staged.jar
      for
        content <- plugins.read(staging / jar).left.map(_ => "cannot read the staged jar")
        sha = sha256(content)
        index <- installed
        replaced = Entry.replaced(index, ids = described.ids, file = jar.spelled)
        _ <- Described.refusals(described) match
          case Vector() => Right(())
          case refusals => Left(refusals.mkString("refused:\n  - ", "\n  - ", ""))
        _ = Described
          .lines(
            described,
            file = jar.spelled,
            sha256 = sha,
            source = staged.from,
            replaced = replaced.map(_.file)
          )
          .foreach(console.line)
        _ <- Either.cond(
          yes || console.confirm(s"Install ${described.plugins.map(p => s"${p.id} ${p.version}").mkString(", ")}?"),
          (),
          "not installed (answer y, or pass --yes when there is no terminal)"
        )
        _ <- replaced.filterNot(_.file == jar.spelled).foldLeft[Either[String, Unit]](Right(())) { (done, entry) =>
          done.flatMap(_ => removedFiles(entry.file))
        }
        _ <- plugins
          .move(from = staging / jar, to = jar)
          .left
          .map(_ => "cannot move the plugin into the plugins directory")
        pom = pomOf(jar)
        _ <-
          if plugins.exists(staging / pom) then
            plugins
              .move(from = staging / pom, to = pom)
              .left
              .map(_ => "cannot move the plugin's POM into the plugins directory")
          else if plugins.exists(pom) then plugins.delete(pom).left.map(_ => "cannot remove the replaced POM")
          else Right(())
        entry = Entry(file = jar.spelled, sha256 = sha, ids = described.ids, source = staged.from)
        _ <- written(Entry.put(index.filterNot(replaced.contains), entry))
        _ <- cleared
      yield
        settled()
        s"installed ${jar.spelled}; histmersion plugin rebuild links it\n"

    private def remove(what: String): Either[String, String] =
      for
        index <- installed
        jars <- jarNames
        hits = jars.filter(file => file == what || index.exists(e => e.file == file && e.ids.contains(what)))
        _ <- Either.cond(hits.nonEmpty, (), s"no installed plugin '$what' (histmersion plugin list)")
        _ <- hits.foldLeft[Either[String, Unit]](Right(()))((done, file) => done.flatMap(_ => removedFiles(file)))
        _ <- written(index.filterNot(entry => hits.contains(entry.file)))
      yield
        settled()
        hits.map(file => s"removed $file").mkString("", "\n", "\n")

    private def listing: Either[String, String] =
      for
        index <- installed
        jars <- jarNames
      yield
        if jars.isEmpty then "no plugins installed\n"
        else
          jars
            .map(file =>
              index.find(_.file == file) match
                case Some(entry) => s"$file  ${entry.ids.mkString(", ")}  from ${entry.source}"
                case None        => s"$file  (dropped in; not described: histmersion plugin add it)"
            )
            .mkString("", "\n", "\n")

    private def passed(arguments: Vector[String]): Either[Failure, String] =
      tools
        .relink(arguments, echo = true)
        .refusing
        .flatMap(answer => Either.cond(answer.exit == 0, "", Failure(answer.exit, refusal(answer))))

    private def settled(): Unit =
      tools.relink(Vector("--resolve"), echo = true) match
        case Right(answer) if answer.exit == 0 => ()
        case Right(answer)                     =>
          console.problem(s"warning: the plugins' dependencies were not resolved now (${refusal(answer)})")
        case Left(reason) => console.problem(s"warning: the plugins' dependencies were not resolved now ($reason)")
      if tools.signing then
        tools.signPlugins() match
          case Right(answer) if answer.exit == 0 => ()
          case Right(answer) => console.problem(s"warning: the plugins manifest was not re-signed (${refusal(answer)})")
          case Left(reason)  => console.problem(s"warning: the plugins manifest was not re-signed ($reason)")

    private def stage(origin: Origin, repositories: Vector[String]): Either[String, Staged] = origin match
      case Origin.Local(path) =>
        for
          root <- Root.lift.parsed(Raw.of(path)).left.map(_ => s"not a file path: $path")
          name <- root.fileName.toRight(s"not a file path: $path")
          _ <- Either.cond(name.spelled.endsWith(".jar"), (), s"not a jar: $path")
          folder <- Files.existing(Location.Scratch, root.parent).left.map(_ => s"no such file: $path")
          content <- folder.read(name).left.map(_ => s"no such file: $path")
          jar <- named(Entry.safe(name.spelled))
          _ <- plugins.write(staging / jar, content).left.map(_ => "cannot stage the jar")
          pom <- named(name.spelled.stripSuffix(".jar") + ".pom")
          _ <- folder
            .read(pom)
            .toOption
            .fold[Either[String, Unit]](Right(()))(text =>
              plugins.write(staging / pomOf(jar), text).left.map(_ => "cannot stage the POM")
            )
        yield Staged(jar, root.spelled)
      case Origin.Url(url) =>
        for
          jar <- named(Entry.safe(url.split('/').lastOption.filter(_.endsWith(".jar")).getOrElse("plugin.jar")))
          _ <- tools.download(url, plugins.path(staging / jar))
          _ = tools.download(url.stripSuffix(".jar") + ".pom", plugins.path(staging / pomOf(jar)))
        yield Staged(jar, url)
      case Origin.Maven(maven) =>
        val listed = (repositories ++ tools.repositories).distinct
        val tried = listed.map(repository => fetched(maven, repository))
        tried
          .collectFirst { case Right(found) => found }
          .toRight(
            s"${maven.spelled}: not found in ${listed.mkString(", ")}: " +
              tried.collect { case Left(reason) => reason }.mkString("; ")
          )

    private def fetched(maven: Coordinates, repository: String): Either[String, Staged] =
      for
        jar <- named(Entry.safe(s"${maven.artifact}-${maven.version}.jar"))
        jarUrl <- maven.url(repository = repository, extension = "jar")
        pomUrl <- maven.url(repository = repository, extension = "pom")
        _ <- tools.download(jarUrl, plugins.path(staging / jar))
        _ <- checked(jarUrl, staging / jar)
        _ <- tools.download(pomUrl, plugins.path(staging / pomOf(jar)))
        _ <- checked(pomUrl, staging / pomOf(jar))
      yield Staged(jar, jarUrl)

    private def checked(url: String, key: Key): Either[String, Unit] =
      val sum = staging / Key("checksum")
      val published = tools
        .download(url + ".sha256", plugins.path(sum))
        .map(_ => "SHA-256")
        .orElse(tools.download(url + ".sha1", plugins.path(sum)).map(_ => "SHA-1"))
      val verdict = for
        algorithm <- published.left.map(_ => s"$url: the repository publishes no .sha256 or .sha1 beside it")
        stated <- plugins.read(sum).left.map(_ => s"$url: cannot read its checksum")
        content <- plugins.read(key).left.map(_ => s"$url: cannot read the download")
        expected = stated.text.trim.takeWhile(!_.isWhitespace).toLowerCase(Locale.ROOT)
        actual = digest(content, algorithm = algorithm)
        _ <- Either.cond(actual == expected, (), s"$url: $algorithm mismatch (published $expected, downloaded $actual)")
      yield ()
      val _ = plugins.delete(sum)
      verdict

    private def removedFiles(file: String): Either[String, Unit] =
      for
        jar <- named(file)
        _ <- plugins.delete(jar).left.map(_ => s"cannot remove $file")
        pom = pomOf(jar)
        _ <-
          if plugins.exists(pom) then plugins.delete(pom).left.map(_ => s"cannot remove ${pom.spelled}") else Right(())
      yield ()

    private def stagingFolder: Either[String, Unit] =
      plugins.folder(staging).left.map(_ => "cannot create the staging folder")

    private def cleared: Either[String, Unit] =
      if !plugins.exists(staging) then Right(())
      else
        plugins
          .list(staging)
          .left
          .map(_ => "cannot list the staging folder")
          .flatMap(
            _.foldLeft[Either[String, Unit]](Right(()))((done, key) =>
              done.flatMap(_ => plugins.delete(key).left.map(_ => "cannot clear the staging folder"))
            )
          )

    private def installed: Either[String, Vector[Entry]] =
      if plugins.exists(indexKey) then
        plugins.read(indexKey).left.map(_ => "cannot read the plugins index").map(content => Entry.parsed(content.text))
      else Right(Vector.empty)

    private def written(entries: Vector[Entry]): Either[String, Unit] =
      plugins.write(indexKey, Content.utf8(Entry.text(entries))).left.map(_ => "cannot write the plugins index")

    private def jarNames: Either[String, Vector[String]] =
      plugins
        .list(Key.Root)
        .left
        .map(_ => "cannot list the plugins directory")
        .map(_.map(_.spelled).filter(name => name.endsWith(".jar") && !name.contains("/")).sorted)

  object PluginInstall:
    def selected(arguments: Vector[String]): Boolean =
      arguments.take(2) match
        case Vector("plugin", "add" | "rm" | "list" | "status" | "rebuild" | "rollback") => true
        case _                                                                           => false

    enum Command derives CanEqual:
      case Add(source: String, yes: Boolean, rebuild: Boolean, repositories: Vector[String])
      case Remove(what: String, rebuild: Boolean)
      case Listing
      case Status
      case Rebuild(flags: Vector[String])
      case Rollback(flags: Vector[String])

    object Command:
      def of(arguments: Vector[String]): Either[String, Command] =
        arguments.drop(1).toList match
          case "add" :: rest =>
            added(rest, Asked(source = None, yes = false, rebuild = false, repositories = Vector.empty))
          case "rm" :: what :: Nil                => Right(Remove(what, rebuild = false))
          case "rm" :: what :: "--rebuild" :: Nil => Right(Remove(what, rebuild = true))
          case "list" :: Nil                      => Right(Listing)
          case "status" :: Nil                    => Right(Status)
          case "rebuild" :: flags if flags.forall(rebuildFlags.contains) && flags.distinct == flags =>
            Right(Rebuild(flags.toVector))
          case "rollback" :: flags if flags.forall(_ == "--no-restart") && flags.size <= 1 =>
            Right(Rollback(flags.toVector))
          case _ => Left(usage)

      def usage: String =
        "usage: plugin add <jar|https-url|group:artifact:version> [--yes] [--rebuild] [--repo <url|dir>]... | " +
          "plugin rm <id|file> [--rebuild] | plugin list | plugin status | " +
          "plugin rebuild [--jvm] [--check] [--no-restart] [--unsigned] [--ignore-memory] | plugin rollback [--no-restart]"

      private def rebuildFlags: Set[String] = Set("--jvm", "--check", "--no-restart", "--unsigned", "--ignore-memory")

      final private case class Asked(
          source: Option[String],
          yes: Boolean,
          rebuild: Boolean,
          repositories: Vector[String]
      )

      private def added(rest: List[String], asked: Asked): Either[String, Command] = rest match
        case Nil =>
          asked.source
            .toRight(usage)
            .map(source => Add(source, yes = asked.yes, rebuild = asked.rebuild, asked.repositories))
        case ("--yes" | "-y") :: tail =>
          added(tail, Asked(asked.source, yes = true, rebuild = asked.rebuild, asked.repositories))
        case "--rebuild" :: tail =>
          added(tail, Asked(asked.source, yes = asked.yes, rebuild = true, asked.repositories))
        case "--repo" :: repository :: tail =>
          added(tail, Asked(asked.source, yes = asked.yes, rebuild = asked.rebuild, asked.repositories :+ repository))
        case flag :: _ if flag.startsWith("-")     => Left(usage)
        case named :: tail if asked.source.isEmpty =>
          added(tail, Asked(Some(named), yes = asked.yes, rebuild = asked.rebuild, asked.repositories))
        case _ => Left(usage)

    final case class Staged(jar: Key, from: String)

    enum Origin derives CanEqual:
      case Local(path: String)
      case Url(url: String)
      case Maven(coordinates: Coordinates)

    final case class Coordinates(group: String, artifact: String, version: String) derives CanEqual:
      def spelled: String = s"$group:$artifact:$version"

      def url(repository: String, extension: String): Either[String, String] =
        val base = repository.stripSuffix("/")
        val located =
          if base.contains(":") then Right(base)
          else
            Root.lift
              .parsed(Raw.of(base))
              .map(_.uri.toString.stripSuffix("/"))
              .left
              .map(_ => s"not a repository: $repository")
        located.map(root => s"$root/${group.replace('.', '/')}/$artifact/$version/$artifact-$version.$extension")

    object Origin:
      def of(source: String): Either[String, Origin] =
        val scheme = source.takeWhile(_ != ':')
        val remote = scheme.nonEmpty && scheme.forall(_.isLetter) && source.drop(scheme.length).startsWith("://")
        if remote && scheme == "https" then Right(Url(source))
        else if remote then Left(s"only https URLs are downloaded: $source")
        else if source.contains("/") || source.endsWith(".jar") then Right(Local(source))
        else
          source.split("::", -1).toVector match
            case Vector(group, rest) =>
              rest.split(':').toVector match
                case Vector(artifact, version) if Vector(group, artifact, version).forall(coordinate) =>
                  Right(Maven(Coordinates(group = group, artifact = s"${artifact}_3", version = version)))
                case _ => Left(s"not group::artifact:version: $source")
            case _ =>
              source.split(':').toVector match
                case Vector(group, artifact, version) if Vector(group, artifact, version).forall(coordinate) =>
                  Right(Maven(Coordinates(group = group, artifact = artifact, version = version)))
                case _ => Right(Local(source))

      private def coordinate(part: String): Boolean =
        part.nonEmpty && part.forall(c => c.isLetterOrDigit || "_.+-".contains(c))

    final case class Entry(file: String, sha256: String, ids: Vector[String], source: String) derives CanEqual

    object Entry:
      def parsed(text: String): Vector[Entry] =
        text.linesIterator.toVector.flatMap(line =>
          line.split('\t').toVector match
            case Vector(file, sha, ids, source) =>
              Vector(
                Entry(file = file, sha256 = sha, ids = ids.split(',').toVector.filter(_.nonEmpty), source = source)
              )
            case _ => Vector.empty
        )

      def text(entries: Vector[Entry]): String =
        entries
          .sortBy(_.file)
          .map(entry =>
            Vector(entry.file, entry.sha256, entry.ids.mkString(","), entry.source).map(flat).mkString("\t")
          )
          .mkString("", "\n", if entries.isEmpty then "" else "\n")

      def put(entries: Vector[Entry], entry: Entry): Vector[Entry] = entries.filterNot(_.file == entry.file) :+ entry

      def replaced(entries: Vector[Entry], ids: Vector[String], file: String): Vector[Entry] =
        entries.filter(entry => entry.file == file || entry.ids.exists(ids.contains))

      def safe(name: String): String = name.map(c => if c.isLetterOrDigit || "._+-".contains(c) then c else '_')

      private def flat(text: String): String = text.map(c => if c == '\t' || c == '\n' then ' ' else c)

    final case class Described(plugins: Vector[Described.Plugin], dependencies: Vector[String], spi: Option[String])
        derives CanEqual:
      def ids: Vector[String] = plugins.map(_.id)

    object Described:
      final case class Plugin(
          id: String,
          version: String,
          spi: String,
          state: String,
          detail: String,
          grants: Vector[(String, String)],
          provides: Vector[(String, String)],
          awaiting: Option[String]
      ) derives CanEqual

      def of(lines: Vector[String]): Described =
        val rows = lines.map(_.split('\t').toVector)
        Described(
          rows.collect { case Vector("plugin", id, version, spi, state, rest*) =>
            Plugin(
              id = id,
              version = version,
              spi = spi,
              state = state,
              detail = rest.mkString("\t"),
              grants = rows.collect { case Vector("grant", `id`, kind, values) => kind -> values },
              provides = rows.collect { case Vector("provides", `id`, kind, contribution) => kind -> contribution },
              awaiting = rows.collectFirst { case Vector("approval", `id`, digest) => digest }
            )
          },
          rows.collect { case Vector("dependency", name) => name },
          rows.collectFirst { case Vector("spi", generation) => generation }
        )

      def refusals(described: Described): Vector[String] =
        if described.plugins.isEmpty then
          Vector("the jar provides no plugin (no META-INF/services/com.histmersion.plugin.api.Plugin entry)")
        else
          described.plugins.collect {
            case plugin if plugin.state == "refused" =>
              s"${plugin.id} ${plugin.version}: ${plugin.detail}"
          }

      def lines(
          described: Described,
          file: String,
          sha256: String,
          source: String,
          replaced: Vector[String]
      ): Vector[String] =
        described.plugins.flatMap { plugin =>
          Vector(s"plugin ${plugin.id} ${plugin.version} · SPI ${plugin.spi} · ${plugin.state}") ++
            Option.when(plugin.state == "failed" && plugin.awaiting.isEmpty)(
              s"  with your settings it does not register yet (it may need settings under histmersion.plugins.${plugin.id}): ${plugin.detail}"
            ) ++
            plugin.provides.map((kind, id) => s"  provides $kind $id") ++
            granted(plugin)
        } ++ Vector(s"file $file · SHA-256 $sha256", s"from $source") ++
          (if described.dependencies.isEmpty then Vector("dependencies: none of its own")
           else described.dependencies.map(name => s"dependency $name")) ++
          replaced.filterNot(_ == file).map(name => s"replaces $name")

      def granted(plugin: Plugin): Vector[String] =
        plugin.grants.map((kind, values) => s"  asks for $kind: ${values.split(',').mkString(", ")}") ++
          plugin.awaiting.toVector.map(digest =>
            s"  these grants (sha256:$digest) need your approval: histmersion plugin approve ${plugin.id}"
          )

    final case class Answer(exit: Int, lines: Vector[String], diagnostics: String) derives CanEqual

    final case class Failure(exit: Int, sentence: String) derives CanEqual

    extension [A](attempt: Either[String, A]) private def refusing: Either[Failure, A] = attempt.left.map(Failure(2, _))

    trait Tools:
      def relink(arguments: Vector[String], echo: Boolean): Either[String, Answer]
      def signPlugins(): Either[String, Answer]
      def download(url: String, target: Root): Either[String, Unit]
      def signing: Boolean
      def repositories: Vector[String]

    final class Live(
        install: Root,
        changes: Vector[Streamed.Change],
        curl: String,
        configured: Vector[String],
        signed: Boolean,
        limits: Streamed.Limits
    )(using console: Console)
        extends Tools:
      def relink(arguments: Vector[String], echo: Boolean): Either[String, Answer] =
        launched(install / Key("bin") / Key("histmersion-relink"), arguments, echo = echo)

      def signPlugins(): Either[String, Answer] =
        launched(install / Key("bin") / Key("histmersion-signing"), Vector("sign-plugins"), echo = true)

      def download(url: String, target: Root): Either[String, Unit] =
        run(Tool.lift.carried(Raw.of(curl)), Vector("-fsSL", "--retry", "2", "-o", target.spelled, url), echo = false)
          .flatMap(answer =>
            Either.cond(
              answer.exit == 0,
              (),
              if answer.exit == 22 then s"$url: not found (HTTP error)"
              else s"$url: curl exited ${answer.exit.toString} ${answer.diagnostics.trim}".trim
            )
          )

      def signing: Boolean = signed

      def repositories: Vector[String] = configured

      private def launched(program: Root, arguments: Vector[String], echo: Boolean): Either[String, Answer] =
        run(Tool.lift.carried(Raw.of(program.spelled)), arguments, echo = echo)

      private def run(tool: Tool, arguments: Vector[String], echo: Boolean): Either[String, Answer] =
        val watch = new Streamed.Watch[Unit]:
          def seen(line: Streamed.Line): Option[Unit] =
            if echo then console.line(line.spelled)
            None
        val launch = Streamed.Launch(
          tool,
          arguments.map(argument => Argument.lift.carried(Raw.of(argument))),
          changes,
          Streamed.Input.lift.carried(Raw.of("")),
          Streamed.Closing.AfterInput,
          limits
        )
        Files
          .existing(Location.Install, install)
          .flatMap(folder =>
            folder.directory(Key.Root) {
              val working = summon[Directory]
              Processes.launching(Map.empty).streamed(launch, working, watch)
            }
          )
          .flatten
          .left
          .map(problems => s"could not run ${arguments.mkString(" ")}: ${problems.toVector.mkString("; ")}")
          .map(ran => Answer(Code.of(ran.exit), ran.lines.map(_.spelled), ran.diagnostics.spelled))

    object Live:
      def limits(minutes: Long, output: Int, grace: Long): Either[String, Streamed.Limits] =
        for
          time <- Run.Time.from(Duration.ofMinutes(minutes)).left.map(_ => "invalid plugin command minutes")
          bytes <- Run.Output.lift.parsed(RawNumber.of(output)).left.map(_ => "invalid plugin command output bytes")
          held <- Run.Grace.lift.parsed(RawLong.of(grace)).left.map(_ => "invalid plugin command grace")
        yield Streamed.Limits(time = time, output = bytes, diagnostics = bytes, drain = held, grace = held)

      val kitVariables: Vector[Service.Name] = Vector(
        Service.Name("HISTMERSION_HOME"),
        Service.Name("HISTMERSION_CONFIG"),
        Service.Name("HISTMERSION_SERVICE"),
        Service.Name("HISTMERSION_SERVICE_LABEL"),
        Service.Name("HISTMERSION_SERVICE_UNIT"),
        Service.Name("HISTMERSION_SERVICE_FILE"),
        Service.Name("HISTMERSION_PORT"),
        Service.Name("HISTMERSION_SERVER_URL"),
        Service.Name("HISTMERSION_JAVA_HOME"),
        Service.Name("HISTMERSION_GRAALVM_HOME"),
        Service.Name("HISTMERSION_GRAALVM_PINS"),
        Service.Name("HISTMERSION_TOOLCHAIN_PLATFORM"),
        Service.Name("HISTMERSION_NATIVE_XMX"),
        Service.Name("HISTMERSION_MACHINE_ID"),
        Service.Name("HISTMERSION_RELINK_HEALTH_SECONDS"),
        Service.Name("HISTMERSION_RELINK_MEMORY_BYTES"),
        Service.Name("HISTMERSION_RELINK_MIN_MEMORY_GB"),
        Service.Name("HISTMERSION_CODESIGN_IDENTITY"),
        Service.Name("HISTMERSION_CODESIGN_KEYCHAIN"),
        Service.Name("HISTMERSION_GPG"),
        Service.Name("HISTMERSION_JVM_OPTS"),
        Service.Name("GNUPGHOME"),
        Service.Name("JAVA_HOME"),
        Service.Name("GRAALVM_HOME"),
        Service.Name("SDKMAN_DIR"),
        Service.Name("XDG_CONFIG_HOME"),
        Service.Name("XDG_DATA_HOME")
      )

      def changes(data: String): Vector[Streamed.Change] =
        kitVariables.map(Streamed.Change.Keep(_)) ++ Option
          .when(data.trim.nonEmpty)(
            Streamed.Change
              .Put(Service.Name.lift.carried(Raw.of("HISTMERSION_DATA_DIR")), Service.Value.lift.carried(Raw.of(data)))
          )
          .toVector

    def dataDirectory(configured: String, home: String, mac: Boolean, xdg: Option[String]): String =
      if configured.trim.nonEmpty then configured.trim
      else if mac then s"$home/Library/Application Support/Histmersion"
      else s"${xdg.filter(_.nonEmpty).getOrElse(s"$home/.local/share")}/histmersion"

    def digest(content: Content, algorithm: String): String =
      val hash = MessageDigest.getInstance(algorithm)
      content.toBytes.foreach(byte => hash.update(byte))
      hash.digest().map(byte => f"${byte & 0xff}%02x").mkString

    def sha256(content: Content): String = digest(content, algorithm = "SHA-256")

    private def refusal(answer: Answer): String =
      val said = answer.diagnostics.linesIterator.map(_.trim).filter(_.nonEmpty).toVector
      (if said.nonEmpty then said else answer.lines.takeRight(5)).mkString("\n")

    private def staging: Key = Key(".staging")

    private def indexKey: Key = Key("index.tsv")

    private def pomOf(jar: Key): Key = Key.lift.parsed(Raw.of(jar.spelled.stripSuffix(".jar") + ".pom")).getOrElse(jar)

    private def named(text: String): Either[String, Key] =
      Key.lift.parsed(Raw.of(text)).left.map(_ => s"invalid file name: $text")

    private type Raw = Raw.T
    private object Raw extends Newtype[String, Pure]:
      def of(text: String): Raw = carry(text)

    private type RawNumber = RawNumber.T
    private object RawNumber extends Newtype[Int, Pure]:
      def of(number: Int): RawNumber = carry(number)

    private type RawLong = RawLong.T
    private object RawLong extends Newtype[Long, Pure]:
      def of(number: Long): RawLong = carry(number)

    private object Code extends Newtype[Int, Pure]:
      def of(exit: ExitCode): Int = unwrap(Code.lift.carried(exit))
}
