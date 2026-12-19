package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** What a provider can do, as the features it has. */
final case class AiCapabilities(features: Set[AiCapabilities.Feature]) derives CanEqual:
  def has(feature: AiCapabilities.Feature): Boolean = features.contains(feature)

object AiCapabilities:
  def default: AiCapabilities = AiCapabilities(Set(Feature.Tools))

  enum Feature derives CanEqual:
    /** The model calls tools; without it a step offers the provider none. */
    case Tools

    /** The upstream holds the answer to its schema; without it the schema still travels in the request. */
    case StructuredOutput

    /** The conversation carries the notes the host's loop adds before each later call (`[Iteration 2 of 6]`) as user
      * messages; without it they are left out.
      */
    case IterationMarkers

    /** The provider's failures are complete sentences, shown as they are; without it the host names the model beside
      * them.
      */
    case VerbatimFailures

    /** The provider spends the person's own subscription, not an API key: the host refuses it while the server listens
      * beyond loopback.
      */
    case PersonalPlan
