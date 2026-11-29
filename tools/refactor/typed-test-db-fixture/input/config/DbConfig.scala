package fixture.config

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

final case class DbConfig(url: DbConfig.Url, user: String)

object DbConfig:
  type Url = Url.T
  object Url extends RefinedType[String, Pure]
