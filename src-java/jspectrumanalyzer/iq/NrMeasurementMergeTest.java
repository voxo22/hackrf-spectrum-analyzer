package jspectrumanalyzer.iq;

import java.util.Collections;

/** Regression checks for independently refreshed NR measurements and decode stages. */
public final class NrMeasurementMergeTest {
    private static NrSignalAnalyzer.Result cell(double level, boolean dmrs, NrPdcchDecoder.Survey survey) {
        NrSignalAnalyzer.Result result = new NrSignalAnalyzer.Result(true, 42, 14, 0,
                .8, .8, 0, 0, 1, 80, "test", Collections.<NrSignalAnalyzer.Candidate>emptyList(),
                dmrs, .9, 0, 0, 1, NrSignalAnalyzer.MibData.EMPTY,
                NrSignalAnalyzer.Sib1Data.EMPTY, NrSignalAnalyzer.LoadData.EMPTY, survey, 15);
        result.levelDbfs = level;
        return result;
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        NrPdschDecoder.Decoded pdsch = new NrPdschDecoder.Decoded(true, .8, .1, .9,
                100, 200, 40, NrLdpcDecoder.Result.EMPTY, new double[0], new double[0], 1, 2, new int[0]);
        NrPdcchDecoder.Survey decoded = new NrPdcchDecoder.Survey(.8, 0, 0, 0, 0, 24, 2, 0, 0,
                NrPdcchDecoder.Dci.EMPTY, pdsch, "");
        NrSignalAnalyzer.Result previous = cell(-40, true, decoded);
        NrSignalAnalyzer.Result current = cell(-55, false, NrPdcchDecoder.Survey.EMPTY);
        NrSignalAnalyzer.Result merged = NrV2SignalAnalyzer.merge(current, previous);
        check(merged.levelDbfs == -55, "new RSSI must survive DMRS and PDSCH retention");
        check(merged.dmrsConfirmed, "confirmed DMRS must survive acquisition");
        check(merged.pdcch.pdsch.demodulated, "PDSCH breadcrumb must survive acquisition");
        merged = NrV2SignalAnalyzer.merge(cell(Double.NaN, true, NrPdcchDecoder.Survey.EMPTY), merged);
        check(merged.levelDbfs == -55, "missing RSSI must retain last measurement");
        check(merged.pdcch.pdsch.demodulated, "missing PDSCH must retain last decode");
    }
}
