package com.histmersion
package domain.personal.notes
import com.histmersion.util.problem.Problem

import com.histmersion.api.personal.Note as WireNote
import com.histmersion.domain.personal.PersonalState.StoredNote
import com.histmersion.domain.personal.{MarkTarget, MarkTime, PersonalUuid, SearchWords}
import com.histmersion.domain.{Described, ItemRef}
import com.histmersion.domain.Title
import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.personal.MarkTime
import com.histmersion.domain.personal.{MarkTarget, MarkTime, TargetLabel}
import com.histmersion.domain.{ItemKey, ItemUid}
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.{Latitude, Longitude, UserId, Year}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.ItemKind
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
final case class Note(
    id: com.histmersion.api.personal.Note.Id,
    target: MarkTarget,
    text: com.histmersion.api.personal.Note.Text,
    title: Title,
    createdAt: MarkTime,
    updatedAt: MarkTime
):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def matches(words: SearchWords): Boolean =
    words.matches(text.value, title.value, target.itemRef.fold("")(_.key.value))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def wire: WireNote = WireNote(
    id,
    target.wire,
    text,
    com.histmersion.api.library.Title(title.value),
    WireNote.At(createdAt.iso.value),
    WireNote.At(updatedAt.iso.value)
  )

object Note:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def idOf(raw: WireNote.Id): Either[Problem, WireNote.Id] =
    val id = Option(raw).fold("")(_.value.trim.toLowerCase(java.util.Locale.ROOT))
    Either.cond(
      PersonalUuid.matches(PersonalUuid.Text(id)),
      WireNote.Id(id),
      Problem.Invalid.Unreadable.here(
        Problem.TypeName.of(WireNote.Id),
        Problem.Raw.of(raw),
        Vector(Problem.Raw("0193f1c4-7b2a-7c3e-9d41-5e6f7a8b9c0d"))
      )
    )

  def of(stored: StoredNote, described: Map[ItemRef, Described]): Note =
    val (target, title) = stored.target.shown(described, stored.targetLabel)
    Note(stored.id, target, stored.text, title, stored.createdAt, stored.updatedAt)

  enum EditRefused:
    case Missing
    case Changed(now: MarkTime)

  final case class Item(key: ItemKey, uids: Set[ItemUid]):
    def holds(note: StoredNote): Boolean = note.target.itemRef.exists(r => r.key == key || r.uid.exists(uids))

  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  final private[notes] case class Row(
      id: com.histmersion.api.personal.Note.Id,
      kind: ItemKind.Wire,
      key: Option[ItemKey],
      uid: Option[ItemUid],
      lat: Option[Latitude],
      lon: Option[Longitude],
      from: Option[Year],
      to: Option[Year],
      body: com.histmersion.api.personal.Note.Text,
      targetLabel: Option[TargetLabel],
      createdAt: MarkTime.Iso,
      updatedAt: MarkTime.Iso
  ) derives DbCodec:
    def stored(user: UserId): Option[StoredNote] =
      MarkTarget
        .ofColumns(kind, key, uid, lat, lon, None, from, to, None)
        .map(t => StoredNote(user, id, t, body, targetLabel, MarkTime.parse(createdAt), MarkTime.parse(updatedAt)))
