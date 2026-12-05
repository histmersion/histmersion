package com.histmersion.plugin.api

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

/** A secret backend, registered under the name a reference starts with: `<name>:<reference>` in any setting the host
  * reads as a credential is answered by the vault registered as `name`. The host asks a vault while it resolves a
  * generation's credentials, before the plugins that use them register, and keeps the answer only in memory.
  */
trait SecretVault:
  def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed]

object SecretVault:
  /** What follows the vault's name and the colon, as the user wrote it. */
  type Reference = Reference.T
  object Reference extends Newtype[String, Pure]

  type Revealed = Revealed.T
  object Revealed extends Newtype[String, Pure]
