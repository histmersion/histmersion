package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Registry, SourceFetcher}

final case class FetchOrder[A](steps: Vector[Staged.Contribution[A]], unregistered: Vector[Registry.Id])

object FetchOrder:
  enum Path derives CanEqual:
    case LegalOnly, AnyAllowed

  enum Unauthorised derives CanEqual:
    case Allowed, Withheld

  enum Gate derives CanEqual:
    case Asked, Withheld

  def of[A](registered: Vector[Staged.Contribution[A]], chain: Vector[Registry.Id]): FetchOrder[A] =
    val listed = chain.distinct
    val named = listed.flatMap(id => registered.find(_.id == id))
    val rest = registered.filterNot(contribution => listed.contains(contribution.id))
    FetchOrder(named ++ rest, listed.filterNot(id => registered.exists(_.id == id)))

  def gate(access: SourceFetcher.Access, path: Path, unauthorised: Unauthorised): Gate = access match
    case SourceFetcher.Access.Open | SourceFetcher.Access.Subscription => Gate.Asked
    case SourceFetcher.Access.Unauthorised                             =>
      (path, unauthorised) match
        case (Path.AnyAllowed, Unauthorised.Allowed) => Gate.Asked
        case _                                       => Gate.Withheld
