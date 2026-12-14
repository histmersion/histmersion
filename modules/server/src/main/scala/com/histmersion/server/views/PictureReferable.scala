package com.histmersion
package server.views

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.assets.IdentityService
import kernel.boundary.json.Uuid
import util.identity.{Record, Referable, Reference}

final class PictureReferable(pictures: IdentityService) extends Referable:
  def kinds: Set[Reference.Kind] = Set(Reference.Kind.Picture)

  private def records(keys: Set[Reference.Key], uids: Set[Id[Record]]): Either[Problems, PictureReferable.Known] =
    val asked = keys.flatMap(key => Uuid.parsed(Uuid.lift.carried(key)).map(Id.of[Record])) ++ uids
    pictures
      .known(asked)
      .map(found =>
        PictureReferable.Known(
          Referable.Records.of(
            Referable.Known(
              live = found.pictures
                .map(picture =>
                  Reference.Key.lift.carried(Uuid.written(picture.uid)) -> Referable.Kept(
                    Some(picture.uid),
                    picture.caption.fold(Reference.Label.lift.carried(picture.name))(Reference.Label.lift.carried(_))
                  )
                )
                .toMap,
              aliases = Map.empty
            ),
            found.fates
          ),
          found.pictures
            .map(picture =>
              Reference.Key.lift.carried(Uuid.written(picture.uid)) -> picture.caption
                .map(Reference.Label.lift.carried(_))
            )
            .toMap
        )
      )

  def resolve(kind: Reference.Kind, key: Reference.Key): Either[Problems, Option[Reference]] =
    records(Set(key), Set.empty).map(_.records.lookup(kind, key))

  def describe(references: Set[Reference]): Either[Problems, Map[Reference, Referable.Described]] =
    records(references.map(_.key), references.flatMap(_.uid)).map(found =>
      references
        .flatMap(reference =>
          found.records
            .described(reference)
            .map(description =>
              reference -> Referable.Described(
                description.key,
                found.captions.getOrElse(description.key, description.title),
                description.state
              )
            )
        )
        .toMap
    )

object PictureReferable:
  final private case class Known(records: Referable.Records, captions: Map[Reference.Key, Option[Reference.Label]])
