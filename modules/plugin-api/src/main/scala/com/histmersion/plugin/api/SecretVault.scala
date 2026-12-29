package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** A secret backend, registered under the name a reference starts with: `<name>:<reference>` in any setting the host
  * reads as a credential is answered by the vault registered as `name`. The host asks a vault once every plugin of the
  * generation has registered, before the generation is used, and keeps the answer only in memory.
  */
trait SecretVault:
  def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed]

  /** Every reference naming this vault in one generation, asked at once and each only once, so a vault that must be
    * unlocked (a password, a hardware key's touch) is unlocked once for all of them. The answer holds one entry per
    * reference, in the order asked; a reference the answer leaves out is refused as `Broken(Internal)`. The default
    * asks [[resolve]] for each.
    */
  def resolveAll(
      references: Vector[SecretVault.Reference]
  ): Vector[(SecretVault.Reference, Either[Plugin.Failure, SecretVault.Revealed])] =
    references.map(reference => reference -> resolve(reference))

object SecretVault:
  /** What follows the vault's name and the colon, as the user wrote it. */
  type Reference = Reference.T
  object Reference extends Plugin.Value[String]

  type Revealed = Revealed.T
  object Revealed extends Plugin.Value[String]
