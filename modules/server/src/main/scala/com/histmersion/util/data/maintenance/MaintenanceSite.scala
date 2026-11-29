package com.histmersion
package util.data.maintenance

import com.histmersion.config.AppConfig

import javax.sql.DataSource

final case class MaintenanceSite(dataSource: DataSource, settings: AppConfig)
