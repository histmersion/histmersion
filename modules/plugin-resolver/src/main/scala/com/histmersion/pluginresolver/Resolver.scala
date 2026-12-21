package com.histmersion
package pluginresolver

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import kernel.boundary.faults.Faults
import util.console.Console
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key, Location, Root, StorageProblem}

import coursierapi.{Dependency, Fetch, FetchResult, MavenRepository, Repository, ResolutionParams, Version}
import io.github.iltotore.iron.constraint.any.Pure
import org.w3c.dom.Element
import org.xml.sax.helpers.DefaultHandler

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

import scala.jdk.CollectionConverters.*
import scala.util.Using

object Resolver:
  enum Rejection extends Problem derives CanEqual:
    case Arguments, Pom, Modules, Exclusions, DependencyNames, Versions, FileName

    def outcome: Outcome = this match
      case Arguments | Modules | Exclusions | FileName => Outcome.Usage
      case Pom | DependencyNames | Versions            => Outcome.Refused

    def message: String = this match
      case Arguments       => "usage: pluginResolver resolve --kit <dir> --lib <dir> [--repo <url>] [--check] <jar>..."
      case Pom             => "a plugin needs one valid POM beside its jar or embedded in it"
      case Modules         => "the kit module list is malformed or contains duplicate modules"
      case Exclusions      => "the kit exclusion list is malformed"
      case DependencyNames => "two plugin dependencies share a jar name"
      case Versions        => "a plugin requires a newer module version than the kit ships"
      case FileName        => "a file name is invalid"

  final case class Coordinates(group: String, artifact: String, version: String) derives CanEqual:
    def key: String = s"$group:$artifact"
    def dependency: Dependency = Dependency.of(group, artifact, version)
    def jar: String = s"$artifact-$version.jar"

  final case class Request(kit: Root, lib: Root, repositories: List[String], check: Boolean, jars: List[Root])

  private type Raw = Raw.T
  private object Raw extends Newtype[String, Pure]:
    def of(text: String): Raw = carry(text)

  private def refused[A](problem: Rejection): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  def attempted[A](work: => Either[Problems, A]): Either[Problems, A] =
    try work
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(fault))

  def run(arguments: List[String], console: Console): Int =
    parse(arguments).flatMap(resolve(_, console)) match
      case Right(())      => 0
      case Left(problems) =>
        problems.toVector.foreach { problem =>
          val message = problem match
            case rejection: Rejection => rejection.message
            case _                    => "storage or repository operation failed"
          console.problem(s"pluginResolver: $message")
        }
        problems.toVector
          .map(_.outcome match
            case Outcome.Usage       => 1
            case Outcome.Refused     => 2
            case Outcome.Unreachable => 3
            case Outcome.NotFound    => 4
            case Outcome.Conflict    => 5
            case Outcome.Unavailable => 6
            case Outcome.Fault       => 7
            case Outcome.Unknown     => 8)
          .max

  private def root(text: String): Either[Problems, Root] =
    Root.lift.parsed(Raw.of(text)).left.map(_ => NonEmptyVector.one(Rejection.FileName))

  private def key(text: String): Either[Problems, Key] =
    Key.lift.parsed(Raw.of(text)).left.map(_ => NonEmptyVector.one(Rejection.FileName))

  private def read(path: Root): Either[Problems, Content] =
    for
      name <- path.fileName.toRight(NonEmptyVector.one(Rejection.FileName))
      files <- Files.existing(Location.RelinkKit, path.parent)
      content <- files.read(name)
    yield content

  private def optional(path: Root): Either[Problems, Option[Content]] =
    read(path) match
      case Right(content) => Right(Some(content))
      case Left(problems) =>
        if problems.toVector.forall {
            case StorageProblem.Missing(_, _) | StorageProblem.Absent(_, _) => true
            case _                                                          => false
          }
        then Right(None)
        else Left(problems)

  private def write(path: Root, content: Content): Either[Problems, Unit] =
    for
      name <- path.fileName.toRight(NonEmptyVector.one(Rejection.FileName))
      files <- Files.mount(Location.RelinkKit, path.parent)
      _ <- files.write(name, content)
    yield ()

  private def lines(path: Root): Either[Problems, List[String]] =
    optional(path).map(_.toList.flatMap(_.text.linesIterator))

  private def traverse[A, B](values: List[A])(work: A => Either[Problems, B]): Either[Problems, List[B]] =
    val results = values.map(work)
    NonEmptyVector
      .from(results.flatMap(_.left.toOption.toList.flatMap(_.toVector)).toVector)
      .toLeft(results.collect { case Right(value) => value })

  def coordinates(pom: Content): Either[Problems, Coordinates] = attempted {
    val factory = DocumentBuilderFactory.newDefaultInstance()
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
    factory.setExpandEntityReferences(false)
    val builder = factory.newDocumentBuilder()
    builder.setErrorHandler(DefaultHandler())
    val document = builder.parse(ByteArrayInputStream(Array.from(pom.toBytes)))
    val project = document.getDocumentElement
    def child(element: Element, name: String): Option[Element] =
      val children = element.getChildNodes
      Iterator.range(0, children.getLength).map(children.item).collectFirst {
        case entry: Element if entry.getTagName == name => entry
      }
    def text(element: Element, name: String): Option[String] =
      child(element, name).map(_.getTextContent.trim).filter(_.nonEmpty)
    def inherited(name: String): Option[String] =
      text(project, name).orElse(child(project, "parent").flatMap(text(_, name)))
    val found = for
      group <- inherited("groupId")
      artifact <- text(project, "artifactId")
      version <- inherited("version")
      if Option(document.getDoctype).isEmpty && project.getTagName == "project" &&
        List(group, artifact, version).forall(_.matches("[A-Za-z0-9_+.-]+"))
    yield Coordinates(group = group, artifact = artifact, version = version)
    found.toRight(NonEmptyVector.one(Rejection.Pom))
  }

  def parse(arguments: List[String]): Either[Problems, Request] = attempted {
    def loop(
        rest: List[String],
        kit: Option[Root],
        lib: Option[Root],
        repositories: List[String],
        check: Boolean
    ): Either[Problems, Request] = rest match
      case "--kit" :: path :: tail =>
        root(path).flatMap(value => loop(rest = tail, kit = Some(value), lib = lib, repositories = repositories, check))
      case "--lib" :: path :: tail =>
        root(path).flatMap(value => loop(rest = tail, kit = kit, lib = Some(value), repositories = repositories, check))
      case "--repo" :: repository :: tail =>
        loop(rest = tail, kit = kit, lib = lib, repositories = repositories :+ repository, check)
      case "--histmersion-repo" :: path :: tail =>
        root(path).flatMap(value =>
          loop(rest = tail, kit = kit, lib = lib, repositories = repositories :+ value.uri.toString, check)
        )
      case "--check" :: tail => loop(rest = tail, kit = kit, lib = lib, repositories = repositories, check = true)
      case flag :: _ if flag.startsWith("--") => refused(Rejection.Arguments)
      case jars                               =>
        for
          kit <- kit.toRight(NonEmptyVector.one(Rejection.Arguments))
          lib <- lib.toRight(NonEmptyVector.one(Rejection.Arguments))
          jars <- traverse(jars)(root)
        yield Request(kit = kit, lib = lib, repositories, check, jars)
    arguments match
      case "resolve" :: rest => loop(rest = rest, kit = None, lib = None, repositories = Nil, check = false)
      case _                 => refused(Rejection.Arguments)
  }

  def shipped(lines: List[String]): Either[Problems, Map[String, String]] =
    traverse(lines.filter(_.nonEmpty)) { line =>
      line.split(":").toList match
        case group :: artifact :: version :: Nil => Right(s"$group:$artifact" -> version)
        case _                                   => refused(Rejection.Modules)
    }.flatMap { entries =>
      if entries.map(_._1).distinct.size == entries.size then Right(entries.toMap)
      else refused(Rejection.Modules)
    }

  def conflicts(dependencies: List[Coordinates], modules: Map[String, String]): List[Coordinates] =
    dependencies
      .filter(dependency => modules.get(dependency.key).exists(Version.compare(dependency.version, _) > 0))
      .distinct
      .sortBy(_.key)

  private def beside(jar: Root): Either[Problems, Root] =
    jar.fileName
      .toRight(NonEmptyVector.one(Rejection.FileName))
      .flatMap(name => key(name.toString.stripSuffix(".jar") + ".pom").map(jar.parent / _))

  private def pom(jar: Content): Either[Problems, Content] = attempted {
    Using.resource(ZipInputStream(ByteArrayInputStream(Array.from(jar.toBytes)))) { archive =>
      val entries = Iterator
        .continually(Option(archive.getNextEntry))
        .takeWhile(_.nonEmpty)
        .flatten
        .filter(entry => entry.getName.startsWith("META-INF/maven/") && entry.getName.endsWith("/pom.xml"))
        .map(_ => Content.of(IArray.unsafeFromArray(archive.readAllBytes())))
        .toList
      entries match
        case only :: Nil => Right(only)
        case _           => refused(Rejection.Pom)
    }
  }

  private def staged(jar: Root, temporary: Files): Either[Problems, Coordinates] =
    for
      content <- read(jar)
      adjacent <- beside(jar)
      published <- optional(adjacent)
      metadata <- published.fold(pom(content))(Right(_))
      module <- coordinates(metadata)
      directory <- key(s"${module.group.replace('.', '/')}/${module.artifact}/${module.version}")
      jarName <- key(module.jar)
      pomName <- key(s"${module.artifact}-${module.version}.pom")
      _ <- temporary.write(directory / jarName, content)
      _ <- temporary.write(directory / pomName, metadata)
    yield module

  private def fetched(
      roots: List[Coordinates],
      excluded: List[String],
      repositories: List[Repository]
  ): Either[Problems, FetchResult] = attempted {
    traverse(excluded) { entry =>
      entry.split(":").toList match
        case group :: artifact :: Nil => Right(group -> artifact)
        case _                        => refused(Rejection.Exclusions)
    }.map { exclusions =>
      val params = exclusions.foldLeft(ResolutionParams.create()) { case (params, (group, artifact)) =>
        params.addExclusion(group, artifact)
      }
      Fetch
        .create()
        .withRepositories(repositories*)
        .withDependencies(roots.map(_.dependency)*)
        .withResolutionParams(params)
        .fetchResult()
    }
  }

  private def inputs(jars: List[Root]): Either[Problems, List[String]] =
    traverse(jars) { jar =>
      for
        content <- read(jar)
        adjacent <- beside(jar)
        metadata <- optional(adjacent)
      yield (jar -> content) :: metadata.toList.map(adjacent -> _)
    }.map(_.flatten.sortBy(_._1.fileName.map(_.toString)).map { (path, content) =>
      val digest = MessageDigest
        .getInstance("SHA-256")
        .digest(Array.from(content.toBytes))
        .map(byte => f"${byte & 0xff}%02x")
        .mkString
      s"$digest  ${path.fileName.fold("")(_.toString)}"
    })

  private def record(path: Root, values: List[String]): Either[Problems, Unit] =
    write(path, Content.utf8(values.mkString("", "\n", if values.isEmpty then "" else "\n")))

  def resolve(request: Request, console: Console): Either[Problems, Unit] = attempted {
    Files
      .temporary(Location.RelinkKit) {
        val temporary = summon[Files]
        for
          manifest <- read(request.kit / Key("modules"))
          modules <- shipped(manifest.text.linesIterator.toList)
          excluded <- lines(request.kit / Key("excludes"))
          roots <- traverse(request.jars)(jar => staged(jar, temporary))
          stored <- lines(request.lib / Key("repositories"))
          named = (request.repositories ++ stored).distinct
          remote <- traverse(named)(name =>
            if name.contains(":") then Right(MavenRepository.of(name))
            else root(name).map(path => MavenRepository.of(path.uri.toString))
          )
          repositories = MavenRepository.of(temporary.path(Key.Root).uri.toString) :: remote ::: List(
            Repository.central()
          )
          _ <- traverse(roots) { root =>
            fetched(roots = List(root), excluded = excluded, repositories).flatMap { result =>
              val dependencies = result.getDependencies.asScala.toList.map(dependency =>
                Coordinates(
                  group = dependency.getModule.getOrganization,
                  artifact = dependency.getModule.getName,
                  version = dependency.getVersion
                )
              )
              if conflicts(dependencies, modules).isEmpty then Right(()) else refused(Rejection.Versions)
            }
          }
          dependencies <-
            if roots.isEmpty then Right(Nil)
            else
              fetched(roots = roots, excluded = excluded ++ modules.keys.toList.sorted, repositories).map(result =>
                result.getArtifacts.asScala.toList
                  .map(entry => Root.fromFile(entry.getValue))
                  .filterNot(path => roots.exists(root => path.fileName.exists(_.toString == root.jar)))
                  .sortBy(_.fileName.map(_.toString))
              )
          names <- traverse(dependencies)(path => path.fileName.toRight(NonEmptyVector.one(Rejection.FileName)))
          _ <- if names.distinct.size == names.size then Right(()) else refused(Rejection.DependencyNames)
          _ <-
            if request.check then Right(())
            else
              for
                _ <- traverse(dependencies) { path =>
                  for
                    content <- read(path)
                    name <- path.fileName.toRight(NonEmptyVector.one(Rejection.FileName))
                    _ <- write(request.lib / name, content)
                  yield ()
                }
                recorded <- inputs(request.jars)
                _ <- record(request.lib / Key("classpath"), names.map(_.toString))
                _ <- record(request.lib / Key("inputs"), recorded)
                _ <- record(request.lib / Key("repositories"), named)
              yield ()
        yield console.line(s"resolved ${dependencies.size} plugin dependencies")
      }
      .flatten
  }
