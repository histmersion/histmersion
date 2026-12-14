package com.histmersion
package domain.media.links

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, AssetService, SourceFacts}
import util.database.SharedState
import util.database.SharedTransactor
import util.identity.{Record, Referable}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.annotation.tailrec

trait AssetLinkService:
  def list(query: AssetLink.Query): Either[Problems, Vector[AssetLink]]
  def create(input: AssetLink.Input, creator: Creator)(using Granted.MediaWrite): Either[Problems, AssetLink]
  def delete(number: AssetLink.Number, creator: Creator)(using Granted.MediaWrite): Either[Problems, AssetLink.Deleted]

object AssetLinkService:
  def apply(
      transactor: Transactor & SharedTransactor,
      repository: AssetLink.Repository,
      sources: SourceFacts,
      aliases: LinkAliases,
      site: AssetService.Site
  ): AssetLinkService = Implementation(transactor, repository, sources, aliases, site)

  private def prepared(input: AssetLink.Input, creator: Creator, site: AssetService.Site): AssetLink.Prepared =
    val at = Asset.Time.of(site.clock)
    AssetLink.Prepared(
      uid = site.ids.next[AssetLink](),
      input = input,
      provenance = Asset.Provenance(creator = creator, created = Some(at), updated = at, origin = site.origin)
    )

  private def missing(input: AssetLink.Input): Problems =
    NonEmptyVector.one(Asset.Problem.MissingFigure(input.source, input.name))

  final private class Implementation(
      transactor: Transactor & SharedTransactor,
      repository: AssetLink.Repository,
      sources: SourceFacts,
      aliases: LinkAliases,
      site: AssetService.Site
  ) extends AssetLinkService:
    private def canonical(query: AssetLink.Query)(using ReadTx): Either[Problems, AssetLink.Query] =
      for
        source <- query.source.fold[Either[Problems, Option[Asset.Source]]](Right(None))(asked =>
          aliases.source(asked).map(Some(_))
        )
        target <- (query.kind.flatMap(AssetLink.Kind.from), query.target) match
          case (Some(kind), Some(key)) => aliases.target(AssetLink.Target(kind, key)).map(found => Some(found.key))
          case _                       => Right(query.target)
      yield query.modify(_.source).setTo(source).modify(_.target).setTo(target)

    def list(query: AssetLink.Query): Either[Problems, Vector[AssetLink]] =
      transactor.readOnly(transactor.read(canonical(AssetLink.Query.normalized(query)).flatMap(repository.list)))

    def create(input: AssetLink.Input, creator: Creator)(using Granted.MediaWrite): Either[Problems, AssetLink] =
      val incoming = prepared(input, creator, site)
      transactor.atomically {
        transactor.write { (transaction: WriteTx) ?=>
          for
            source <- aliases.source(input.source)
            key <- sources
              .locked(source)
              .left
              .map(_.map {
                case Asset.Problem.MissingSource(_) => Asset.Problem.MissingFigure(input.source, input.name)
                case other                          => other
              })
            exists <- repository.figure(key, input.name)
            _ <- exists.toRight(missing(input))
            target <- aliases.target(input.target)
            current = input.modify(_.source).setTo(key).modify(_.target).setTo(target)
            previous <- repository.list(AssetLink.Query(Some(key), Some(input.name), None, None))
            saved <- previous.find(_.prepared.input == current) match
              case Some(existing) => Right(existing)
              case None           => repository.insert(incoming.modify(_.input).setTo(current))
          yield saved
        }
      }

    def delete(number: AssetLink.Number, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, AssetLink.Deleted] =
      transactor.write(repository.delete(number))

  final class InMemory[S](
      state: SharedState[S],
      memory: AssetService.Memory[S],
      aliases: LinkAliases.Memory[S],
      site: AssetService.Site
  ) extends AssetLinkService:
    @tailrec private def changed[A](change: S => Either[Problems, (S, A)]): Either[Problems, A] =
      val before = state.get()
      change(before) match
        case Left(problems)         => Left(problems)
        case Right((after, result)) =>
          if state.compareAndSet(before = before, after = after) then Right(result) else changed(change)

    def list(query: AssetLink.Query): Either[Problems, Vector[AssetLink]] = state.readOnly {
      val before = state.get();
      val asked = AssetLink.Query.normalized(query);
      for
        source <- asked.source.fold[Either[Problems, Option[Asset.Source]]](Right(None))(source =>
          aliases.source(before, source).map(Some(_))
        )
        target <- (asked.kind.flatMap(AssetLink.Kind.from), asked.target) match
          case (Some(kind), Some(key)) =>
            aliases.target(before, AssetLink.Target(kind, key)).map(found => Some(found.key))
          case _ => Right(asked.target)
        canonical = asked.modify(_.source).setTo(source).modify(_.target).setTo(target)
      yield memory.media(before).links.filter(link => canonical.matches(link.prepared.input)).sortBy(_.number)
    }

    def create(input: AssetLink.Input, creator: Creator)(using Granted.MediaWrite): Either[Problems, AssetLink] =
      state.atomically {
        val incoming = prepared(input, creator, site);
        changed { before =>
          for
            source <- aliases.source(before, input.source)
            media = memory.media(before)
            _ <- Either.cond(
              media.assets.values.exists(asset => asset.origin.belongsTo(source) && asset.figure.name == input.name),
              (),
              missing(input)
            )
            target <- aliases.target(before, input.target)
            current = input.modify(_.source).setTo(source).modify(_.target).setTo(target)
          yield media.links.find(_.prepared.input == current) match
            case Some(existing) => before -> existing
            case None           =>
              val number = AssetLink.Number.next(media.lastLink)
              val link = AssetLink(number, incoming.modify(_.input).setTo(current))
              memory.updated(before, media.modify(_.links).using(_ :+ link).modify(_.lastLink).setTo(number)) -> link
        }
      }

    def delete(number: AssetLink.Number, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, AssetLink.Deleted] =
      state.joined {
        val at = Referable.Removed.of(site.clock)
        changed { before =>
          val media = memory.media(before)
          val remaining = media.links.filterNot(_.number == number)
          val result =
            if remaining.size != media.links.size then AssetLink.Deleted.Removed else AssetLink.Deleted.Absent
          val removed =
            media.links.filter(_.number == number).map(link => Id.lift[Record].carried(link.prepared.uid) -> at)
          Right(
            memory.updated(
              before,
              media.modify(_.links).setTo(remaining).modify(_.removed).using(_ ++ removed)
            ) -> result
          )
        }
      }
