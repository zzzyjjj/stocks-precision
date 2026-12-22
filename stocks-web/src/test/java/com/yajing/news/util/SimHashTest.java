package com.yajing.news.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SimHashTest {

    @Test
    void isDeterministicAndRoundTripsHex() {
        long hash = SimHash.compute("Acme Therapeutics Announces FDA Approval");
        assertThat(SimHash.compute("Acme Therapeutics Announces FDA Approval")).isEqualTo(hash);
        assertThat(SimHash.fromHex(SimHash.toHex(hash))).isEqualTo(hash);
        assertThat(SimHash.toHex(hash)).hasSize(16);
    }

    @Test
    void nearDuplicateTitlesAreCloserThanUnrelatedTitles() {
        String base = "Acme Therapeutics Announces FDA Approval of Lead Drug Candidate";
        long original = SimHash.compute(base);
        long near = SimHash.compute("Acme Therapeutics Announces FDA Approval of Lead Drug Candidate Today");
        long far = SimHash.compute("Beta Mobility Prices Public Offering of Common Stock Units");
        assertThat(SimHash.hamming(original, near)).isLessThan(SimHash.hamming(original, far));
    }

    @Test
    void handlesChineseText() {
        long hash = SimHash.compute("某科技公司宣布获得监管批准");
        assertThat(hash).isNotZero();
        assertThat(SimHash.hamming(hash, SimHash.compute("某科技公司宣布获得监管批准"))).isZero();
    }
}
