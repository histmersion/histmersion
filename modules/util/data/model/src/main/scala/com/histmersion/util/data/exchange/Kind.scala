package com.histmersion
package util.data.exchange

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum Kind derives CanEqual:
  case Source, Finding, Article, ArticleVersion, Asset, AssetLink, Attestation, Event, Goal, QueueItem, Place, Period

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
  type Name = Name.T
  object Name extends Newtype[String, Pure]
