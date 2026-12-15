package com.histmersion
package util.data.exchange

import kernel.Newtype
import util.identity.Record

import io.github.iltotore.iron.constraint.any.Pure

enum Kind derives CanEqual:
  case Source, Finding, Article, ArticleVersion, Asset, AssetLink, Attestation, Event, Goal, QueueItem, Place, Period

  def record: Record.Kind = this match
    case Source         => Record.Kind("source")
    case Finding        => Record.Kind("finding")
    case Article        => Record.Kind("article")
    case ArticleVersion => Record.Kind("article-version")
    case Asset          => Record.Kind("asset")
    case AssetLink      => Record.Kind("asset-link")
    case Attestation    => Record.Kind("attestation")
    case Event          => Record.Kind("event")
    case Goal           => Record.Kind("goal")
    case QueueItem      => Record.Kind("queue-item")
    case Place          => Record.Kind("place")
    case Period         => Record.Kind("period")

  def name: Kind.Name = this match
    case Source         => Kind.Name("Source")
    case Finding        => Kind.Name("Finding")
    case Article        => Kind.Name("Article")
    case ArticleVersion => Kind.Name("ArticleVersion")
    case Asset          => Kind.Name("Asset")
    case AssetLink      => Kind.Name("AssetLink")
    case Attestation    => Kind.Name("Attestation")
    case Event          => Kind.Name("Event")
    case Goal           => Kind.Name("Goal")
    case QueueItem      => Kind.Name("QueueItem")
    case Place          => Kind.Name("Place")
    case Period         => Kind.Name("Period")

  def entry: Entry.Name = this match
    case Source         => Entry.Name("entities/sources.ndjson")
    case Finding        => Entry.Name("entities/findings.ndjson")
    case Article        => Entry.Name("entities/articles.ndjson")
    case ArticleVersion => Entry.Name("entities/article-versions.ndjson")
    case Asset          => Entry.Name("entities/assets.ndjson")
    case AssetLink      => Entry.Name("entities/asset-links.ndjson")
    case Attestation    => Entry.Name("entities/attestations.ndjson")
    case Event          => Entry.Name("entities/events.ndjson")
    case Goal           => Entry.Name("entities/goals.ndjson")
    case QueueItem      => Entry.Name("entities/queue.ndjson")
    case Place          => Entry.Name("entities/places.ndjson")
    case Period         => Entry.Name("entities/periods.ndjson")

object Kind:
  def fromRecord(value: Record.Kind): Option[Kind] = values.find(_.record == value)
  type Name = Name.T
  object Name extends Newtype[String, Pure]
