package com.histmersion
package domain.research.data

import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Rename, SourceService}
import domain.research.articles.{Article, ArticleExchange, ResearchReferrer, Slug}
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

import java.time.Clock

object ResearchImports:
  private enum Rebuild:
    case All
    case Selected(uids: Set[Id[Record]])

  final private case class Preimage(exact: Vector[Article], referred: Option[Article]):
    def accepts(article: Article): Boolean =
      exact.contains(article) || referred.exists(_.modify(_.updated).setTo(article.updated) == article)

  private enum Change:
    case Ready(command: ArticleExchange.Import)
    case Retained(row: ResearchLine.Version, slug: Slug, updated: Article.Time, by: Creator)

  final private case class Batch(
      commands: Map[ImportBindings.Dispatch, Vector[Change]],
      rebuild: Rebuild,
      preimages: Map[Id[Record], Preimage],
      versions: Set[Id[Record]],
      snapshots: Map[Id[Record], Carried.Mark],
      tombstones: Vector[Tombstone],
      blobs: Set[Bundle.Digest]
  ) extends ImportBindings.Batch:
    def owner: Contribution.Owner = ResearchProtocol.contribution.owner
    def entries: Vector[Entry] = ResearchProtocol.contribution.carried
    def originals: Vector[ImportBindings.Original] = Vector.empty

  final class Preparation(articles: ArticleExchange, sources: SourceService, site: Carried.Site)
      extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val written = plan.rows
        .filter(row => row.decision == BundlePlan.Decision.Insert || row.decision == BundlePlan.Decision.FastForward)
        .map(_.line.uid)
        .toSet
      for
        current <- articles.snapshot
        _ <- Either.cond(
          plan.merge.effects.snapshots.subsetOf(current.articles.map(_.uid).toSet),
          (),
          NonEmptyVector.one(Bundle.Refused.InvalidPage)
        )
        known <- sources.known(
          Set.empty,
          plan.rows.filter(row => row.line.kind == Kind.Source && written(row.line.uid)).map(_.line.uid).toSet
        )
        renamed <- plan.rows
          .filter(row => row.line.kind == Kind.Source && written(row.line.uid))
          .foldLeft[Either[Problems, Vector[(Rename, Set[Citekey])]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              target <- Citekey.lift
                .parsed(
                  plan.merge.renames
                    .find(value => value.uid == row.line.uid && value.kind == Kind.Source)
                    .fold(row.line.label)(_.to)
                )
                .left
                .map(_ => NonEmptyVector.one(Bundle.Refused.InvalidPage))
              next <- known.sources.find(_.uid == row.line.uid).filter(_.citekey != target) match
                case None           => Right(found)
                case Some(previous) =>
                  for
                    rename <- Rename.of(from = previous.citekey, to = target)
                    shorts <- previous.citekey.shortForms.foldLeft[Either[Problems, Set[Citekey]]](Right(Set.empty)) {
                      (done, key) =>
                        for
                          found <- done
                          resolved <- sources.current(key)
                        yield if resolved.contains(previous.citekey) then found + key else found
                    }
                  yield found :+ (rename -> shorts)
            yield next
          }
        anticipated <- renamed.foldLeft[Either[Problems, Vector[Article]]](Right(current.articles)) { (done, change) =>
          done.flatMap { previous =>
            val retexts = ResearchReferrer
              .retexted(previous, Set.empty, change._1, change._2, site.clock)
              .map(_._1)
              .map(value => value.slug -> value)
              .toMap
            previous.foldLeft[Either[Problems, Vector[Article]]](Right(Vector.empty)) { (done, article) =>
              for
                found <- done
                next <- retexts
                  .get(article.slug)
                  .fold[Either[Problems, Article]](Right(article))(value =>
                    Article.Rename.Retext.applied(article, value, creator).map(_._1)
                  )
              yield found :+ next
            }
          }
        }
        incoming <- read[ResearchLine.Article](plan.preview, Kind.Article.entry)
        versions <- read[ResearchLine.Version](plan.preview, Kind.ArticleVersion.entry)
        aliases <- read[ResearchLine.Alias](plan.preview, Entry.Name("entities/article-aliases.ndjson"))
        models <- incoming
          .filter(row => written(row.uid))
          .foldLeft[Either[Problems, Vector[Article]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              model <- row.model(Bundle.File.Lines(1))
              local = anticipated.find(_.uid == model.uid)
            yield found :+ model
              .modify(_.created)
              .setTo(Some(Article.Time.lift.carried(Bundle.Time.now(site.clock))))
              .modify(_.filter)
              .setTo(local.flatMap(_.filter))
              .modify(_.reasons)
              .setTo(local.fold(Map.empty[Article.Target, Article.Rationale])(_.reasons))
          }
        offered <- read[ResearchLine.Annotation](plan.preview, ResearchLine.Annotation.entry)
        annotations <- offered
          .filter(row =>
            written(row.articleUid) || current.articles
              .find(_.uid == row.articleUid)
              .exists(article =>
                row.touched.exists(at =>
                  Bundle.Time
                    .newer(row, Bundle.Time.lift.carried(at), Some(current.touched(article)))
                    .nonEmpty
                )
              )
          )
          .foldLeft[Either[Problems, Vector[ArticleExchange.Import]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              annotation <- row.model(Bundle.File.Lines(1))
            yield found :+ ArticleExchange.Import.Annotated(annotation)
          }
        slugs = (current.articles ++ models.reverse).map(article => article.uid -> article.slug).toMap
        retained <- versions
          .filter(row => written(row.uid))
          .sortBy(row => row.bodySha256 -> row.uid)
          .foldLeft[Either[Problems, Vector[Change]]](Right(Vector.empty)) { (done, row) =>
            val invalid =
              NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.ArticleVersion.entry, Bundle.File.Lines(1)))
            for
              found <- done
              _ <- blobs.describe(row.bodySha256)
              updated <- row.versionOf.time.toRight(invalid)
              by <- row.creator.fold(Some(Creator.unrecorded))(_.creator).toRight(invalid)
              slug <- slugs.get(row.articleUid).toRight(invalid)
            yield found :+ Change.Retained(row, slug, updated, by)
          }
        extra <- plan.merge.effects.versions
          .foldLeft[Either[Problems, Vector[ArticleExchange.Version]]](Right(Vector.empty)) { (done, version) =>
            for
              found <- done
              article <- (models ++ current.articles)
                .find(_.uid == version.article)
                .toRight(NonEmptyVector.one(Bundle.Refused.InvalidPage))
            yield found :+ ArticleExchange.Version(
              Carried.Mark(site.ids.next[Record](), site.origin, Bundle.Time.now(site.clock), Creator.unrecorded),
              article.uid,
              Article.Version.Saved(
                Article.Version.Id.after(None),
                Article.Version(
                  article.slug,
                  Article.Body.lift.carried(version.body),
                  version.summary.map(Article.Summary.lift.carried(_)),
                  updated = Article.Time.lift.carried(version.versionOf),
                  Creator.unrecorded,
                  replaced = Article.Time.lift.carried(Bundle.Time.now(site.clock))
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
            val selected: Vector[Change] =
              if entry.record.contains(Kind.Article) then
                if step.stage == Entry.Stage.Derived then Vector.empty
                else if first.contains(step) then renames.map(Change.Ready(_))
                else (stored ++ removed).map(Change.Ready(_))
              else if entry.record.contains(Kind.ArticleVersion) then
                extra.map(version => Change.Ready(ArticleExchange.Import.Retained(version))) ++ retained
              else if entry.name == ResearchLine.Annotation.entry then annotations.map(Change.Ready(_))
              else
                aliases.map(value =>
                  Change.Ready(ArticleExchange.Import.Aliased(value.transformInto[ArticleExchange.Alias]))
                )
            ImportBindings.Dispatch(ResearchProtocol.contribution.owner, entry.name, step) -> selected
          }
        }.toMap
        val rebuild =
          if plan.rows.exists(row => row.line.kind == Kind.Source && row.decision == BundlePlan.Decision.Insert) ||
            plan.merge.renames.exists(_.kind == Kind.Source)
          then Rebuild.All
          else Rebuild.Selected(models.map(_.uid).toSet)
        Batch(
          commands,
          rebuild,
          current.articles
            .map(article =>
              article.uid -> Preimage(
                Vector(article) ++
                  renames.collect { case ArticleExchange.Import.Stored(value, _) if value.uid == article.uid => value },
                anticipated.find(value => value.uid == article.uid && value != article)
              )
            )
            .toMap,
          current.versions.map(_.mark.uid).toSet,
          plan.merge.effects.snapshots.toVector
            .sortWith(_.precedes(_))
            .map(uid =>
              uid -> Carried.Mark(site.ids.next[Record](), site.origin, Bundle.Time.now(site.clock), Creator.unrecorded)
            )
            .toMap,
          plan.tombstones,
          versions.filter(row => written(row.uid)).map(_.bodySha256).toSet
        )

  final class Writer(articles: ArticleExchange, sources: SourceService, identity: IdentityExchange, clock: Clock)
      extends ImportBindings.Writer:
    def owner: Contribution.Owner = ResearchProtocol.contribution.owner
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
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
          articles.snapshot.flatMap { current =>
            prepared.commands
              .getOrElse(dispatch, Vector.empty)
              .foldLeft[Either[Problems, Unit]](Right(()))((done, pending) =>
                done
                  .flatMap(_ => resolved(pending, blobs))
                  .flatMap(change =>
                    Right[Problems, Unit](())
                      .flatMap { _ =>
                        change match
                          case ArticleExchange.Import.Stored(article, _) =>
                            val previous = current.articles.find(_.uid == article.uid)
                            for
                              _ <- Either.cond(
                                previous.fold(!prepared.preimages.contains(article.uid))(value =>
                                  prepared.preimages.get(article.uid).exists(_.accepts(value))
                                ),
                                (),
                                NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
                              )
                              _ <- previous
                                .zip(prepared.snapshots.get(article.uid))
                                .filter(_ => dispatch.step.rank == Entry.Rank(43))
                                .fold[Either[Problems, Unit]](Right(())) { (before, allocated) =>
                                  val at = Article.Time.following(before.updated, clock)
                                  val mark = allocated.modify(_.updated).setTo(Bundle.Time.lift.carried(at))
                                  val version = ArticleExchange.Version(
                                    mark,
                                    before.uid,
                                    Article.Version.Saved(
                                      Article.Version.Id.after(None),
                                      Article.Version(
                                        before.slug,
                                        before.body,
                                        before.summary,
                                        updated = before.updated,
                                        Creator.unrecorded,
                                        replaced = at
                                      )
                                    )
                                  )
                                  for
                                    _ <- articles.imported(ArticleExchange.Import.Retained(version), creator)
                                    _ <- identity.revive(mark.uid)
                                  yield ()
                                }
                              _ <- articles
                                .imported(ArticleExchange.Import.Stored(article, previous.map(_.updated)), creator)
                            yield ()
                          case ArticleExchange.Import.Retained(incoming) =>
                            current.versions
                              .filter(value =>
                                !prepared.versions(value.mark.uid) && value.mark.uid != incoming.mark.uid &&
                                  value.articleUid == incoming.articleUid &&
                                  value.saved.version.body == incoming.saved.version.body &&
                                  value.saved.version.summary == incoming.saved.version.summary &&
                                  value.saved.version.updated == incoming.saved.version.updated
                              )
                              .foldLeft[Either[Problems, Unit]](Right(())) { (done, duplicate) =>
                                done.flatMap(_ =>
                                  articles.imported(ArticleExchange.Import.RemovedVersion(duplicate.mark.uid), creator)
                                )
                              }
                              .flatMap(_ => articles.imported(change, creator))
                          case ArticleExchange.Import.Aliased(_) | ArticleExchange.Import.Linked(_, _) |
                              ArticleExchange.Import.RemovedArticle(_) | ArticleExchange.Import.RemovedVersion(_) |
                              ArticleExchange.Import.Annotated(_) =>
                            articles.imported(change, creator)
                      }
                      .flatMap { _ =>
                        change match
                          case ArticleExchange.Import.Stored(article, _)  => identity.revive(article.uid)
                          case ArticleExchange.Import.Retained(version)   => identity.revive(version.mark.uid)
                          case ArticleExchange.Import.RemovedArticle(uid) =>
                            prepared.tombstones
                              .find(_.record == uid)
                              .fold[Either[Problems, Unit]](Left(NonEmptyVector.one(Bundle.Refused.InvalidPage)))(
                                identity.bury
                              )
                          case ArticleExchange.Import.RemovedVersion(uid) =>
                            prepared.tombstones
                              .find(_.record == uid)
                              .fold[Either[Problems, Unit]](Left(NonEmptyVector.one(Bundle.Refused.InvalidPage)))(
                                identity.bury
                              )
                          case ArticleExchange.Import.Aliased(_) | ArticleExchange.Import.Linked(_, _) |
                              ArticleExchange.Import.Annotated(_) =>
                            Right(())
                      }
                  )
              )
          }
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))

    private def resolved(pending: Change, blobs: ImportBindings.Blobs^): Either[Problems, ArticleExchange.Import] =
      pending match
        case Change.Ready(command)                   => Right(command)
        case Change.Retained(row, slug, updated, by) =>
          blobs
            .texts(Set(row.bodySha256))
            .flatMap(_.get(row.bodySha256).toRight(NonEmptyVector.one(Bundle.Refused.MissingBlob(row.bodySha256))))
            .map(body =>
              ArticleExchange.Import.Retained(
                ArticleExchange.Version(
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
              )
            )

  private def read[A: JsonValueCodec](entries: Vector[PlanMerge.Entry], name: Entry.Name): Either[Problems, Vector[A]] =
    try Right(entries.filter(_.name == name).map(entry => readFromString[A](Text.raw(entry.payload))))
    catch
      case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, Bundle.File.Lines(1))))

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
