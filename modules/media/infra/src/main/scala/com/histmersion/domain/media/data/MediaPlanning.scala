package com.histmersion
package domain.media.data

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.assets.{AssetPlan, Bytes}
import domain.media.links.{AssetLink, AssetLinkPlan}
import domain.media.stored.exchange.{AssetLine, AssetLinkLine}
import kernel.Newtype
import util.data.exchange.{Bundle, BundlePlan, Entry, Kind, PlanRelabels}
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final private[media] class MediaPlanning(codec: Bundle.Codec) extends MediaPlan.Encoding:
  private def entry(kind: Kind): Entry = MediaProtocol.contribution.carried.find(_.record.contains(kind)).get
  private def stamped(kind: Kind, payload: Bundle.Payload): Either[Problems, Bundle.Payload] =
    codec.stamped(entry(kind), payload, Bundle.File.Lines(1))

  def figure(value: AssetLine): Either[Problems, MediaPlan.Figure] =
    for
      _ <- value.checked(Bundle.File.Lines(1))
      payload <- stamped(Kind.Asset, Text.payload(writeToString(value)))
      saved = readFromString[AssetLine](Text.raw(payload))
      revision <- saved.rev.toRight(
        NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Asset.entry, Bundle.File.Lines(1)))
      )
    yield MediaPlan.Figure(
      saved
        .into[AssetPlan.Figure]
        .withFieldComputed(_.source, _.sourceUid)
        .withFieldComputed(_.sha256, value => Bytes.Digest.lift.carried(value.sha256))
        .transform,
      BundlePlan.Line(
        Kind.Asset,
        foreign = saved.uid,
        uid = saved.uid,
        PlanRelabels.Label.lift.carried(saved.name),
        foreignRev = BundlePlan.Rev.lift.carried(revision),
        rev = BundlePlan.Rev.lift.carried(revision),
        BundlePlan.Presence.Live,
        Some(saved.sourceUid),
        Vector(BundlePlan.Dependency(owner = saved.uid, target = saved.sourceUid, BundlePlan.Requirement.Required)),
        payload
      )
    )

  def link(value: AssetLinkLine, source: Option[Id[Record]]): Either[Problems, MediaPlan.Link] =
    for
      _ <- value.checked(Bundle.File.Lines(1))
      payload <- stamped(Kind.AssetLink, Text.payload(writeToString(value)))
      saved = readFromString[AssetLinkLine](Text.raw(payload))
      revision <- saved.rev.toRight(
        NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.AssetLink.entry, Bundle.File.Lines(1)))
      )
      relation <- AssetLink.Relation
        .from(saved.relation)
        .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.AssetLink.entry, Bundle.File.Lines(1))))
      kind <- AssetLink.Kind
        .from(saved.targetType)
        .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.AssetLink.entry, Bundle.File.Lines(1))))
    yield MediaPlan.Link(
      saved
        .into[AssetLinkPlan.Link]
        .withFieldComputed(_.asset, _.assetUid)
        .withFieldConst(_.relation, relation)
        .withFieldConst(_.kind, kind)
        .withFieldComputed(
          _.target,
          value =>
            value.targetUid
              .fold[AssetLinkPlan.Target](AssetLinkPlan.Target.Label(value.targetId))(AssetLinkPlan.Target.Referable(_))
        )
        .transform,
      BundlePlan.Line(
        Kind.AssetLink,
        foreign = saved.uid,
        uid = saved.uid,
        Text.label(saved.uid),
        foreignRev = BundlePlan.Rev.lift.carried(revision),
        rev = BundlePlan.Rev.lift.carried(revision),
        BundlePlan.Presence.Live,
        source,
        Vector(
          BundlePlan.Dependency(owner = saved.uid, target = saved.assetUid, BundlePlan.Requirement.Required)
        ) ++ saved.targetUid
          .map(uid => BundlePlan.Dependency(owner = saved.uid, target = uid, BundlePlan.Requirement.Optional)),
        payload
      )
    )

  def figure(row: MediaPlan.Figure, value: AssetPlan.Figure): Either[Problems, MediaPlan.Figure] =
    val previous = readFromString[AssetLine](Text.raw(row.line.payload))
    figure(
      previous.modify(_.uid).setTo(value.uid).modify(_.sourceUid).setTo(value.source).modify(_.name).setTo(value.name)
    ).map(next =>
      next.modify(_.line.foreign).setTo(row.line.foreign).modify(_.line.foreignRev).setTo(row.line.foreignRev)
    )

  def link(
      row: MediaPlan.Link,
      value: AssetLinkPlan.Link,
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, MediaPlan.Link] =
    val previous = readFromString[AssetLinkLine](Text.raw(row.line.payload))
    val target = value.target match
      case AssetLinkPlan.Target.Referable(uid) => Some(uid)
      case AssetLinkPlan.Target.Label(_)       => None
    val key = value.target match
      case AssetLinkPlan.Target.Referable(uid) => labels.get(uid).fold(previous.targetId)(AssetLink.Key.lift.carried(_))
      case AssetLinkPlan.Target.Label(key)     => key
    link(
      previous
        .modify(_.uid)
        .setTo(value.uid)
        .modify(_.assetUid)
        .setTo(value.asset)
        .modify(_.targetUid)
        .setTo(target)
        .modify(_.targetId)
        .setTo(key),
      row.line.source
    ).map(next =>
      next.modify(_.line.foreign).setTo(row.line.foreign).modify(_.line.foreignRev).setTo(row.line.foreignRev)
    )

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def label(value: Id[Record]): PlanRelabels.Label = PlanRelabels.Label.lift.carried(carry(value.toString))
