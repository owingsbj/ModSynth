package com.gallantrealm.modsynth;

/**
 * Five biquadratic bandpass filters, combined for performance
 */
public final class PentaBandpassFilter {

	double f1, f2, f3, f4, f5;
	double aa1, aa2, aa3, aa4, aa5;
	double aaa1, aaa2, aaa3, aaa4, aaa5;
	double b1, b2, b3, b4, b5;
	double xx, xxx;
	double y1, y2, y3, y4, y5;
	double yy1, yy2, yy3, yy4, yy5;
	double yyy1, yyy2, yyy3, yyy4, yyy5;
	double sample_rate, Q;

	public PentaBandpassFilter(double center_freq, double sample_rate, double Q) {
		f1 = center_freq;
		f2 = center_freq;
		f3 = center_freq;
		f4 = center_freq;
		f5 = center_freq;
		configure(sample_rate, Q);
	}

	public final void reset() {
		xx = xxx = 0;
		yy1 = yyy1 = 0;
		yy2 = yyy2 = 0;
		yy3 = yyy3 = 0;
		yy4 = yyy4 = 0;
		yy5 = yyy5 = 0;
	}

	public final void setQ(double Q) {
		this.Q = (Q == 0) ? 1e-9 : Q;
	}

	public final void configure(double sample_rate, double Q) {
		reset();
		Q = (Q == 0) ? 1e-9 : Q;
		this.sample_rate = sample_rate;
		this.Q = Q;
		setFrequencies(f1, f2, f3, f4, f5);
	}

	public final void copyCoefficientsFrom(PentaBandpassFilter src) {
		f1 = src.f1;
		f2 = src.f2;
		f3 = src.f3;
		f4 = src.f4;
		f5 = src.f5;
		b1 = src.b1;
		b2 = src.b2;
		b3 = src.b3;
		b4 = src.b4;
		b5 = src.b5;
		aa1 = src.aa1;
		aa2 = src.aa2;
		aa3 = src.aa3;
		aa4 = src.aa4;
		aa5 = src.aa5;
		aaa1 = src.aaa1;
		aaa2 = src.aaa2;
		aaa3 = src.aaa3;
		aaa4 = src.aaa4;
		aaa5 = src.aaa5;
		Q = src.Q;
	}

	// allow parameter change while running
	public final void setFrequencies(double cf1, double cf2, double cf3, double cf4, double cf5) {
		f1 = cf1;
		f2 = cf2;
		f3 = cf3;
		f4 = cf4;
		f5 = cf5;
		double twoPiOverRate = 2.0 * Math.PI / sample_rate;
		double invTwoQ = 1.0 / (2.0 * Q);

		double omega1 = twoPiOverRate * cf1;
		double omega2 = twoPiOverRate * cf2;
		double omega3 = twoPiOverRate * cf3;
		double omega4 = twoPiOverRate * cf4;
		double omega5 = twoPiOverRate * cf5;

		double alpha1 = Math.sin(omega1) * invTwoQ;
		double alpha2 = Math.sin(omega2) * invTwoQ;
		double alpha3 = Math.sin(omega3) * invTwoQ;
		double alpha4 = Math.sin(omega4) * invTwoQ;
		double alpha5 = Math.sin(omega5) * invTwoQ;

		double invA1 = 1.0 / (1.0 + alpha1);
		double invA2 = 1.0 / (1.0 + alpha2);
		double invA3 = 1.0 / (1.0 + alpha3);
		double invA4 = 1.0 / (1.0 + alpha4);
		double invA5 = 1.0 / (1.0 + alpha5);

		// Bandpass (prescaled by 1 / a0; b2 == -b0)
		b1 = alpha1 * invA1;
		b2 = alpha2 * invA2;
		b3 = alpha3 * invA3;
		b4 = alpha4 * invA4;
		b5 = alpha5 * invA5;

		aa1 = -2.0 * Math.cos(omega1) * invA1;
		aa2 = -2.0 * Math.cos(omega2) * invA2;
		aa3 = -2.0 * Math.cos(omega3) * invA3;
		aa4 = -2.0 * Math.cos(omega4) * invA4;
		aa5 = -2.0 * Math.cos(omega5) * invA5;

		aaa1 = (1.0 - alpha1) * invA1;
		aaa2 = (1.0 - alpha2) * invA2;
		aaa3 = (1.0 - alpha3) * invA3;
		aaa4 = (1.0 - alpha4) * invA4;
		aaa5 = (1.0 - alpha5) * invA5;
	}

	public final boolean isSilent() {
		return Math.abs(xx) < 1e-12 && Math.abs(xxx) < 1e-12
				&& Math.abs(yy1) < 1e-12 && Math.abs(yyy1) < 1e-12
				&& Math.abs(yy2) < 1e-12 && Math.abs(yyy2) < 1e-12
				&& Math.abs(yy3) < 1e-12 && Math.abs(yyy3) < 1e-12
				&& Math.abs(yy4) < 1e-12 && Math.abs(yyy4) < 1e-12
				&& Math.abs(yy5) < 1e-12 && Math.abs(yyy5) < 1e-12;
	}

	// perform one filtering step
	public final double filter(double x, double l1, double l2, double l3, double l4, double l5) {
		double dx = x - xxx;
		y1 = b1 * dx - aa1 * yy1 - aaa1 * yyy1;
		y2 = b2 * dx - aa2 * yy2 - aaa2 * yyy2;
		y3 = b3 * dx - aa3 * yy3 - aaa3 * yyy3;
		y4 = b4 * dx - aa4 * yy4 - aaa4 * yyy4;
		y5 = b5 * dx - aa5 * yy5 - aaa5 * yyy5;
		xxx = xx;
		xx = x;
		yyy1 = yy1;
		yyy2 = yy2;
		yyy3 = yy3;
		yyy4 = yy4;
		yyy5 = yy5;
		yy1 = y1;
		yy2 = y2;
		yy3 = y3;
		yy4 = y4;
		yy5 = y5;
		return l1 * y1 + l2 * y2 + l3 * y3 + l4 * y4 + l5 * y5;
	}

	// perform a block of filtering steps keeping state and coefficients in locals
	public final void filterBlock(float[] in, double[] accum, int blockSize,
			double[] levels, double[] steps, int offset) {
		double l1 = levels[offset];
		double l2 = levels[offset + 1];
		double l3 = levels[offset + 2];
		double l4 = levels[offset + 3];
		double l5 = levels[offset + 4];
		double s1 = steps[offset];
		double s2 = steps[offset + 1];
		double s3 = steps[offset + 2];
		double s4 = steps[offset + 3];
		double s5 = steps[offset + 4];

		double b1 = this.b1, b2 = this.b2, b3 = this.b3, b4 = this.b4, b5 = this.b5;
		double aa1 = this.aa1, aa2 = this.aa2, aa3 = this.aa3, aa4 = this.aa4, aa5 = this.aa5;
		double aaa1 = this.aaa1, aaa2 = this.aaa2, aaa3 = this.aaa3, aaa4 = this.aaa4, aaa5 = this.aaa5;
		double xx = this.xx, xxx = this.xxx;
		double yy1 = this.yy1, yy2 = this.yy2, yy3 = this.yy3, yy4 = this.yy4, yy5 = this.yy5;
		double yyy1 = this.yyy1, yyy2 = this.yyy2, yyy3 = this.yyy3, yyy4 = this.yyy4, yyy5 = this.yyy5;

		for (int s = 0; s < blockSize; s++) {
			l1 += s1;
			l2 += s2;
			l3 += s3;
			l4 += s4;
			l5 += s5;
			double x = in[s];
			double dx = x - xxx;
			double y1 = b1 * dx - aa1 * yy1 - aaa1 * yyy1;
			double y2 = b2 * dx - aa2 * yy2 - aaa2 * yyy2;
			double y3 = b3 * dx - aa3 * yy3 - aaa3 * yyy3;
			double y4 = b4 * dx - aa4 * yy4 - aaa4 * yyy4;
			double y5 = b5 * dx - aa5 * yy5 - aaa5 * yyy5;
			xxx = xx;
			xx = x;
			yyy1 = yy1;
			yyy2 = yy2;
			yyy3 = yy3;
			yyy4 = yy4;
			yyy5 = yy5;
			yy1 = y1;
			yy2 = y2;
			yy3 = y3;
			yy4 = y4;
			yy5 = y5;
			accum[s] += l1 * y1 + l2 * y2 + l3 * y3 + l4 * y4 + l5 * y5;
		}

		this.xx = xx;
		this.xxx = xxx;
		this.yy1 = yy1;
		this.yy2 = yy2;
		this.yy3 = yy3;
		this.yy4 = yy4;
		this.yy5 = yy5;
		this.yyy1 = yyy1;
		this.yyy2 = yyy2;
		this.yyy3 = yyy3;
		this.yyy4 = yyy4;
		this.yyy5 = yyy5;
		this.y1 = yy1;
		this.y2 = yy2;
		this.y3 = yy3;
		this.y4 = yy4;
		this.y5 = yy5;
		levels[offset] = l1;
		levels[offset + 1] = l2;
		levels[offset + 2] = l3;
		levels[offset + 3] = l4;
		levels[offset + 4] = l5;
	}
}