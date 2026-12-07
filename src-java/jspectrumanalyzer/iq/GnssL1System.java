package jspectrumanalyzer.iq;

/** Constellation identifiers used by the automatic GNSS L1 pipeline. */
enum GnssL1System {
	GPS("GPS L1 C/A"),
	GALILEO("Galileo E1"),
	BEIDOU("BeiDou B1C");

	final String label;
	GnssL1System(String label) { this.label = label; }
}
