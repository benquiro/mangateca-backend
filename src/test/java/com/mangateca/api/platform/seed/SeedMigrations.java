package com.mangateca.api.platform.seed;

import javax.sql.DataSource;

/** Da acceso a {@code SeedDataRunner.migrate} a SeedDataIT, que vive en {@code guard} para correr en todos los PR. */
public final class SeedMigrations {

	private SeedMigrations() {
	}

	public static int migrate(DataSource dataSource, String location, String table) {
		return SeedDataRunner.migrate(dataSource, location, table);
	}

}
