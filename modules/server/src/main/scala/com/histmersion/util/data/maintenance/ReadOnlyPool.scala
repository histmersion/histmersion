package com.histmersion
package util.data.maintenance

import com.zaxxer.hikari.HikariDataSource

import javax.sql.DataSource

final case class ReadOnlyPool(ds: DataSource, own: Option[HikariDataSource])
