package com.histmersion.util.settings.instance

import com.histmersion.api.settings.instance.{Health, Info, Session}
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.operations.grant.Authorizer
import com.histmersion.util.database.Schema
import io.scalaland.chimney.dsl.*

final class InstanceControllers(info: Info, schema: Schema.Version, authorizer: Authorizer):
  def version: Info = info

  def health: Health =
    Health(
      status = Health.Status.Ok,
      db = Health.Database.Ok,
      schemaVersion = Some(schema.transformInto[Health.Version]),
      converter = None,
      warnings = Vector.empty
    )

  def session(using grant: Granted.InstanceRead): Session =
    Session(
      principal = InstanceControllers.principal(grant.principal),
      permissions = authorizer.permitted(grant.principal).map(_.name.transformInto[Session.Name])
    )

object InstanceControllers:
  def principal(principal: Principal): Session.Principal = principal match
    case Principal.Person(_) => Session.Principal.Person
    case Principal.Local     => Session.Principal.Local
    case Principal.Anonymous => Session.Principal.Anonymous
