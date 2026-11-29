package com.histmersion
package config.edit

import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilSettings)
enum SecretRule derives CanEqual:
  case NotSecret

  case FromEnvironment

  case Reference

object SecretRule:

  private val Names = Set("api-key", "password", "session", "service-account-token", "token", "secret")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def looksSecret(leaf: SettingKey.Segment): Boolean =
    Names(leaf.value) || leaf.value.endsWith("-api-key") || leaf.value.endsWith("-password") || leaf.value.endsWith(
      "-token"
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(key: SettingKey): SecretRule =
    if !looksSecret(key.leaf) then NotSecret
    else if key.within(SettingKey.applyUnsafe("histmersion.plugins")) then Reference
    else FromEnvironment
