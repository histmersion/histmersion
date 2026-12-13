package com.histmersion
package util.database

import kernel.{Newtype, Secret}

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import java.time.Duration

final case class DatabaseSettings(
    url: DatabaseSettings.Url,
    login: DatabaseSettings.Login,
    password: Secret[DatabaseSettings.Password],
    poolSize: DatabaseSettings.PoolSize,
    instance: Instance.Key,
    lockCheck: DatabaseSettings.LockCheck,
    query: DatabaseSettings.Query
)

object DatabaseSettings:
  type Url = Url.T
  object Url extends Newtype[String, Pure]:
    private[database] def written(text: String): Url = carry(text)
    private[database] def text(url: Url): String = unwrap(url)

  type Login = Login.T
  object Login extends Newtype[String, Pure]:
    private[database] def written(text: String): Login = carry(text)

  type Password = Password.T
  object Password extends Newtype[String, Pure]

  type PoolSize = PoolSize.T
  object PoolSize extends Newtype[Int, Positive]

  final case class Query(login: Login, password: Secret[Password], limits: Statement.Limits)

  type LockCheck = LockCheck.T
  object LockCheck extends Newtype[Int, Positive]:
    extension (check: LockCheck) def every: Duration = Duration.ofSeconds(unwrap(check).toLong)
