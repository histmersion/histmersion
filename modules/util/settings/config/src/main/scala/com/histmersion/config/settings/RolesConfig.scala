package com.histmersion.config.settings

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.settings.{Catalogue, Roles, Setting}
import hearth.kindlings.sconfigderivation.ConfigReader

final case class RolesConfig(trustedAs: Roles.Name) derives ConfigReader

object RolesConfig:
  final case class Block(auth: RolesConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  private def block: Setting.Key = Setting.Key("histmersion.people.roles")

  def roles(layers: Layers, catalogue: Catalogue, known: Set[Roles.Permission]): Either[Problems, Roles] =
    val keys = (catalogue.settings.map(_.key) ++ layers.opened(catalogue).map(_.key)).distinct
      .filter(key => key != block && key.under(block) == Setting.Placement.Inside)
    val written = keys.map(key => granted(layers, key).map(Roles.Name.lift.carried(key.leaf) -> _))
    val malformed = keys.zip(written).collect { case (key, Left(_)) => Setting.Problem.Malformed(key) }
    for
      read <- NonEmptyVector.from(malformed).toLeft(written.collect { case Right(role) => role }.toMap)
      auth <- ConfigReader[Root]
        .from(layers.resolved.root)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.auth.trusted-as"))))
      roles <- Roles.of(read, auth.histmersion.auth.trustedAs, known)
    yield roles

  private def granted(layers: Layers, key: Setting.Key): Either[Setting.Problem, Vector[Roles.Permission]] =
    val path = Layers.path(key)
    if layers.resolved.hasPath(path) then
      ConfigReader[Vector[Roles.Permission]]
        .from(layers.resolved.getValue(path))
        .left
        .map(_ => Setting.Problem.Malformed(key))
    else Left(Setting.Problem.Malformed(key))
