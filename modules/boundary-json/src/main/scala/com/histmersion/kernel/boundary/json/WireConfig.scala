package com.histmersion
package kernel.boundary.json

import hearth.kindlings.jsoniterderivation.JsoniterConfig

object WireConfig:
  given json: JsoniterConfig =
    JsoniterConfig.default.withCirceLikeObjectEncoding.withEnumAsStrings.withRequireCollectionFields.withEmptyCollectionsAsEmpty
      .withSkipUnexpectedFields(true)

  object OmitNone:
    given json: JsoniterConfig = WireConfig.json.withTransientNone

  object OmitEmpty:
    given json: JsoniterConfig =
      JsoniterConfig.default.withCirceLikeObjectEncoding.withEnumAsStrings.withEmptyCollectionsAsEmpty
        .withSkipUnexpectedFields(true)
        .withTransientEmpty

  object Strict:
    given json: JsoniterConfig =
      JsoniterConfig.default.withCirceLikeObjectEncoding.withEnumAsStrings.withRequireCollectionFields.withEmptyCollectionsAsEmpty
        .withSkipUnexpectedFields(false)
        .withSkipNestedOptionValues
        .withTransientNone
