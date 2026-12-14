//> using scala 3.7.4
//> using dep org.scalameta:scalameta_2.13:4.15.2

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.meta.*
import scala.annotation.tailrec

object ComposeSharedServices:
  def rewritten(source: String): String =
    @tailrec def loop(before: String): String =
      val after = once(before)
      if after == before then after else loop(after)
    loop(source)

  private def once(source: String): String =
    given Dialect = dialects.Scala3.withAllowCaptureChecking(true)
    val tree = source.parse[Source].get
    val stores = Map(
      "AssetStore" -> ("AssetService", List("transactor", "sources", "site"), List("repository" -> "AssetRepo")),
      "DisplayStore" -> (
        "DisplayService",
        List("transactor", "sources", "targets", "site"),
        List("assets" -> "AssetRepo", "pictures" -> "DisplayedRepo")
      ),
      "PictureStore" -> (
        "PictureService",
        List("transactor", "sources", "targets", "site"),
        List("assets" -> "AssetRepo")
      ),
      "ReadStore" -> ("ReadService", List("transactor", "sources"), List("repository" -> "MediaRepo")),
      "AssetLinkStore" -> (
        "AssetLinkService",
        List("transactor", "sources", "aliases", "site"),
        List("repository" -> "AssetLinkRepo")
      )
    )
    def ancestry(node: Tree): List[Tree] = node.parent.toList.flatMap(parent => parent :: ancestry(parent))
    def transactorOf(node: Tree): String =
      ancestry(node)
        .collectFirst {
          case outer: Term.Apply if Set("EventLinkService", "AssetLinkService").contains(outer.fun.syntax) =>
            outer.argClause.values
              .collectFirst { case Term.Assign(Term.Name("transactor"), value) =>
                value.syntax
              }
              .getOrElse(outer.argClause.values.head.syntax)
        }
        .getOrElse(if source.contains("database.transactor") then "database.transactor" else "transactor")
    val calls = tree.collect {
      case application: Term.Apply if stores.contains(application.fun.syntax) =>
        val (service, parameters, repositories) = stores(application.fun.syntax)
        require(application.argClause.values.size == parameters.size)
        val arguments = application.argClause.values.zip(parameters).map {
          case (Term.Assign(name, value), _) => s"${name.syntax} = ${value.syntax}"
          case (value, name)                 => s"$name = ${value.syntax}"
        } ++ repositories.map((name, repository) => s"$name = $repository()")
        (application.pos, s"$service(${arguments.mkString(", ")})")
      case application: Term.Apply
          if application.fun.syntax == "IdentityStore" && application.argClause.values.size == 2 =>
        val transactor = application.argClause.values.head
        val records = application.argClause.values(1)
        (
          application.pos,
          s"IdentityService(${transactor.syntax}, IdentityStore(), RecordService(${transactor.syntax}, ${records.syntax}))"
        )
      case application: Term.Apply
          if application.fun.syntax == "PostgresEventLinkRepository" &&
            !application.argClause.values.head.syntax.startsWith("EventReadService(") =>
        val repository = application.argClause.values.head
        (repository.pos, s"EventReadService(${transactorOf(application)}, ${repository.syntax})")
      case application: Term.Apply
          if application.fun.syntax == "TileRepo" &&
            !application.argClause.values.head.syntax.startsWith("TileRead(") =>
        val repository = application.argClause.values.head
        (repository.pos, s"TileRead(${repository.syntax})")
      case application: Term.Apply
          if Set("CatalogueLinkAliases", "CatalogueTargetFacts")(application.fun.syntax) &&
            !application.argClause.values.head.syntax.startsWith("PictureSiteService(") =>
        val repository = application.argClause.values.head
        (repository.pos, s"PictureSiteService(${transactorOf(application)}, ${repository.syntax})")
      case application: Term.Apply
          if application.fun.syntax == "AcquisitionItems" &&
            !application.argClause.values.head.syntax.startsWith("QueueItemService(") =>
        val transactor = application.argClause.values.head
        (transactor.pos, s"QueueItemService(${transactor.syntax}, PostgresQueueItemRepository())")
    }
    if calls.isEmpty then source
    else
      val selected = calls.filterNot { (position, _) =>
        calls.exists((nested, _) => nested.start > position.start && nested.end <= position.end)
      }
      val removed = tree.collect {
        case application: Term.Apply if stores.contains(application.fun.syntax) => application.fun.syntax
      }.toSet
      val imports = tree.collect {
        case imported: Import if imported.importers.exists(_.importees.exists {
              case Importee.Name(name) => removed(name.value)
              case _                   => false
            }) =>
          val kept = imported.importers.flatMap { importer =>
            val names = importer.importees.filterNot {
              case Importee.Name(name) => removed(name.value)
              case _                   => false
            }
            Option.when(names.nonEmpty)(importer.copy(importees = names))
          }
          (imported.pos, if kept.isEmpty then "" else Import(kept).syntax)
      }
      val changed =
        (selected ++ imports).sortBy(_._1.start).reverse.foldLeft(source) { case (text, (position, replacement)) =>
          text.substring(0, position.start) + replacement + text.substring(position.end)
        }
      val needed = List(
        "IdentityService" -> "domain.media.assets.IdentityService",
        "RecordService" -> "util.identity.RecordService",
        "EventReadService" -> "domain.catalogue.events.EventReadService",
        "TileRead" -> "domain.catalogue.events.TileRead",
        "PictureSiteService" -> "domain.catalogue.places.PictureSiteService",
        "QueueItemService" -> "domain.library.ingest.QueueItemService",
        "PostgresQueueItemRepository" -> "domain.library.ingest.PostgresQueueItemRepository"
      ) ++ List(
        "AssetService",
        "DisplayService",
        "PictureService",
        "ReadService",
        "AssetRepo",
        "DisplayedRepo",
        "MediaRepo"
      )
        .map(name => name -> s"domain.media.assets.$name") ++ List("AssetLinkService", "AssetLinkRepo").map(name =>
        name -> s"domain.media.links.$name"
      )
      val additions = needed
        .filter((name, _) => calls.exists(_._2.contains(name)))
        .filterNot((name, _) => tree.collect { case found: Name if found.value == name => found }.nonEmpty)
        .map((_, path) => s"import com.histmersion.$path\n")
        .mkString
      val insertion = tree.collect { case imported: Import => imported.pos.start }.min
      changed.substring(0, insertion) + additions + changed.substring(insertion)

  def main(arguments: Array[String]): Unit =
    if arguments.toVector == Vector("--self-test") then
      val root = Path.of("tools/refactor/compose-shared-services-fixture")
      val expected = Files.readString(root.resolve("expected.scala.txt"), UTF_8)
      require(rewritten(Files.readString(root.resolve("input.scala.txt"), UTF_8)) == expected)
      require(rewritten(expected) == expected)
      val store = Files.readString(root.resolve("store-input.scala.txt"), UTF_8)
      val composed = Files.readString(root.resolve("store-expected.scala.txt"), UTF_8)
      require(rewritten(store) == composed)
      require(rewritten(composed) == composed)
      println("service composition: fixture and idempotence passed")
    else
      arguments.foreach { file =>
        val path = Path.of(file)
        val before = Files.readString(path, UTF_8)
        val after = rewritten(before)
        if before != after then
          val _ = Files.writeString(path, after, UTF_8)
          println(file)
      }
