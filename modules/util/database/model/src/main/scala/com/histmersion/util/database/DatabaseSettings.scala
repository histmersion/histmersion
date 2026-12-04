package com.histmersion.util.database

import com.histmersion.kernel.{Newtype, Secret}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

final case class DatabaseSettings(
    url: DatabaseSettings.Url,
    login: DatabaseSettings.Login,
    password: Secret[DatabaseSettings.Password],
    poolSize: DatabaseSettings.PoolSize,
    instance: Instance.Key
)

object DatabaseSettings:
  type Url = Url.T
  object Url extends Newtype[String, Pure]:
    private[database] def written(text: String): Url = carry(text)

  type Login = Login.T
  object Login extends Newtype[String, Pure]:
    private[database] def written(text: String): Login = carry(text)

  type Password = Password.T
  object Password extends Newtype[String, Pure]

  type PoolSize = PoolSize.T
  object PoolSize extends Newtype[Int, Positive]
