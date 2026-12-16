package com.histmersion
package domain.research.data

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.sources.SourceService
import domain.research.articles.{Article, ArticleExchange}
import domain.research.stored.ResearchLine
import kernel.Newtype
import util.data.exchange.{Bundle, BundlePlan, Carried, Entry, ImportBindings, Kind, MergePlanner, PlanMerge}
import util.data.registry.Contribution
import util.identity.{IdentityExchange, Record, Tombstone}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

object ResearchImports:
  private enum Rebuild:
    case All
    case Selected(uids: Set[Id[Record]])

  final private case class Batch(
      commands: Map[ImportBindings.Dispatch, Vector[ArticleExchange.Import]],
      rebuild: Rebuild,
      tombstones: Vector[Tombstone],
      blobs: Set[Bundle.Digest]
  ) extends ImportBindings.Batch:
    def owner: Contribution.Owner = ResearchProtocol.contribution.owner
    def entries: Vector[Entry] = ResearchProtocol.contribution.carried
    def originals: Vector[ImportBindings.Original] = Vector.empty

  final class Preparation(articles: ArticleExchange, site: Carried.Site) extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val _ = creator
      val written = plan.rows
        .filter(row => row.decision == BundlePlan.Decision.Insert || row.decision == BundlePlan.Decision.FastForward)
        .map(_.line.uid)
        .toSet
      for
        current <- articles.snapshot
        incoming <- read[ResearchLine.Article](plan.preview, Kind.Article.entry)
        versions <- read[ResearchLine.Version](plan.preview, Kind.ArticleVersion.entry)
        aliases <- read[ResearchLine.Alias](plan.preview, Entry.Name("entities/article-aliases.ndjson"))
        models <- incoming
          .filter(row => written(row.uid))
          .foldLeft[Either[Problems, Vector[Article]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              model <- row.model(Bundle.File.Lines(1))
            yield found :+ model.modify(_.created).setTo(Some(Article.Time.lift.carried(Bundle.Time.now(site.clock))))
          }
        texts <- blobs.texts(versions.filter(row => written(row.uid)).map(_.bodySha256).toSet)
        retained <- versions
          .filter(row => written(row.uid))
          .sortBy(row => row.bodySha256 -> row.uid)
          .foldLeft[Either[Problems, Vector[ArticleExchange.Version]]](Right(Vector.empty)) { (done, row) =>
            val invalid =
              NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.ArticleVersion.entry, Bundle.File.Lines(1)))
            for
              found <- done
              body <- texts.get(row.bodySha256).toRight(NonEmptyVector.one(Bundle.Refused.MissingBlob(row.bodySha256)))
              updated <- row.versionOf.time.toRight(invalid)
              by <- row.creator.fold(Some(Creator.unrecorded))(_.creator).toRight(invalid)
              slug <- (models ++ current.articles).find(_.uid == row.articleUid).map(_.slug).toRight(invalid)
            yield found :+ ArticleExchange.Version(
              Carried.Mark(row.uid, row.origin, Bundle.Time.lift.carried(row.updatedAt), by),
              row.articleUid,
              Article.Version.Saved(
                Article.Version.Id.after(None),
                Article.Version(
                  slug,
                  Article.Body.lift.carried(body),
                  row.summary,
                  updated = updated,
                  by,
                  replaced = row.updatedAt
                )
              )
            )
          }
      yield
        val stored = models.map(article =>
          ArticleExchange.Import.Stored(
            article,
            current.articles.find(_.uid == article.uid).map(_.updated)
          )
        )
        val renames = models.flatMap(article =>
          current.articles
            .find(old => old.uid == article.uid && old.slug != article.slug)
            .map(old => ArticleExchange.Import.Stored(old.modify(_.slug).setTo(article.slug), Some(old.updated)))
        )
        val removed = plan.rows.filter(_.decision == BundlePlan.Decision.Delete).flatMap { row =>
          row.line.kind match
            case Kind.Article        => Vector(ArticleExchange.Import.RemovedArticle(row.line.uid))
            case Kind.ArticleVersion => Vector(ArticleExchange.Import.RemovedVersion(row.line.uid))
            case Kind.Source | Kind.Finding | Kind.Asset | Kind.AssetLink | Kind.Attestation | Kind.Event | Kind.Goal |
                Kind.QueueItem | Kind.Place | Kind.Period =>
              Vector.empty
        }
        val commands = ResearchProtocol.contribution.carried.flatMap { entry =>
          val first = entry.steps.filter(_.stage == Entry.Stage.Rows).minByOption(_.rank)
          entry.steps.map { step =>
            val selected: Vector[ArticleExchange.Import] =
              if entry.record.contains(Kind.Article) then
                if step.stage == Entry.Stage.Derived then Vector.empty
                else if first.contains(step) then renames
                else stored ++ removed
              else if entry.record.contains(Kind.ArticleVersion) then retained.map(ArticleExchange.Import.Retained(_))
              else aliases.map(value => ArticleExchange.Import.Aliased(value.transformInto[ArticleExchange.Alias]))
            ImportBindings.Dispatch(ResearchProtocol.contribution.owner, entry.name, step) -> selected
          }
        }.toMap
        val rebuild =
          if plan.rows.exists(row => row.line.kind == Kind.Source && row.decision == BundlePlan.Decision.Insert) ||
            plan.merge.renames.exists(_.kind == Kind.Source)
          then Rebuild.All
          else Rebuild.Selected(models.map(_.uid).toSet)
        Batch(commands, rebuild, plan.tombstones, versions.filter(row => written(row.uid)).map(_.bodySha256).toSet)

  final class Writer(articles: ArticleExchange, sources: SourceService, identity: IdentityExchange)
      extends ImportBindings.Writer:
    def owner: Contribution.Owner = ResearchProtocol.contribution.owner
    def write(batch: ImportBindings.Batch, dispatch: ImportBindings.Dispatch, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      given Creator = creator
      batch match
        case prepared: Batch if dispatch.step.stage == Entry.Stage.Derived =>
          for
            current <- articles.snapshot
            selected = prepared.rebuild match
              case Rebuild.All            => current.articles
              case Rebuild.Selected(uids) => current.articles.filter(article => uids(article.uid))
            known <- sources.known(selected.flatMap(_.body.targets.flatMap(_.citekey)).toSet, Set.empty)
            canonical = known.renamed ++ known.sources.map(source => source.citekey -> source.citekey)
            _ <- selected.foldLeft[Either[Problems, Unit]](Right(())) { (done, article) =>
              done.flatMap(_ =>
                articles.imported(
                  ArticleExchange.Import.Linked(
                    article.slug,
                    Article.Link.of(article.slug, article.body, canonical)
                  ),
                  creator
                )
              )
            }
          yield ()
        case prepared: Batch =>
          prepared.commands
            .getOrElse(dispatch, Vector.empty)
            .foldLeft[Either[Problems, Unit]](Right(()))((done, change) =>
              done.flatMap(_ => articles.imported(change, creator)).flatMap { _ =>
                change match
                  case ArticleExchange.Import.Stored(article, _)  => identity.revive(article.uid)
                  case ArticleExchange.Import.Retained(version)   => identity.revive(version.mark.uid)
                  case ArticleExchange.Import.RemovedArticle(uid) =>
                    prepared.tombstones
                      .find(_.record == uid)
                      .fold[Either[Problems, Unit]](Left(NonEmptyVector.one(Bundle.Refused.InvalidPage)))(identity.bury)
                  case ArticleExchange.Import.RemovedVersion(uid) =>
                    prepared.tombstones
                      .find(_.record == uid)
                      .fold[Either[Problems, Unit]](Left(NonEmptyVector.one(Bundle.Refused.InvalidPage)))(identity.bury)
                  case ArticleExchange.Import.Aliased(_) | ArticleExchange.Import.Linked(_, _) => Right(())
              }
            )
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))

  private def read[A: JsonValueCodec](entries: Vector[PlanMerge.Entry], name: Entry.Name): Either[Problems, Vector[A]] =
    try Right(entries.filter(_.name == name).map(entry => readFromString[A](Text.raw(entry.payload))))
    catch
      case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, Bundle.File.Lines(1))))

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
