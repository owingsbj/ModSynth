package com.gallantrealm.modsynth;

import com.gallantrealm.android.GallantDialog;
import com.gallantrealm.android.RangeSlider;
import com.gallantrealm.android.Translator;
import com.gallantrealm.modsynth.module.CC;
import com.gallantrealm.modsynth.module.Keyboard;
import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnTouchListener;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;

import de.viktorreiser.toolbox.widget.NumberPicker;

public class MidiControlDialog extends GallantDialog {

	public interface PitchBendRangeListener {
		void onPitchBendRangeChanged(int range);
	}

	public static MidiControlDialog lastMidiControlDialog;

	public static View.OnLongClickListener newLongClickListener(final CC cc) {
		return new View.OnLongClickListener() {
			public boolean onLongClick(View v) {
				final MidiControlDialog ccSelect = new MidiControlDialog(v.getContext());
				ccSelect.setCC(cc);
				ccSelect.show();
				lastMidiControlDialog = ccSelect;
				return false;
			}
		};
	}

	public static View.OnLongClickListener newPitchBendLongClickListener(final Keyboard module, final Instrument instrument) {
		return new View.OnLongClickListener() {
			public boolean onLongClick(View v) {
				final MidiControlDialog ccSelect = new MidiControlDialog(v.getContext());
				ccSelect.setCC(module.pitchBendCC);
				ccSelect.setPitchBendRange(module.pitchBendRange, new PitchBendRangeListener() {
					@Override
					public void onPitchBendRangeChanged(int range) {
						if (module.pitchBendRange != range) {
							module.pitchBendRange = range;
							instrument.moduleUpdated(module);
						}
					}
				});
				ccSelect.show();
				lastMidiControlDialog = ccSelect;
				return true;
			}
		};
	}

	/**
	 * This is called by MainActivity whenever a MIDI control changes. This automatically selects that control in the dialog.
	 */
	public static void controlChanged(Activity activity, final int cc) {
		if (lastMidiControlDialog != null && lastMidiControlDialog.isShowing()) {
			activity.runOnUiThread(new Runnable() {
				public void run() {
					if (lastMidiControlDialog != null && lastMidiControlDialog.controlPick != null) {
						lastMidiControlDialog.controlPick.setCurrent(cc);
						lastMidiControlDialog.updateCC();
					}
				}
			});
		}
	}

	ClientModel clientModel = ClientModel.getClientModel();

	TextView titleText;
	View pitchBendRangeRow;
	NumberPicker pitchBendRangePick;
	NumberPicker controlPick;
	RangeSlider valueRangeSlider;
	CheckBox invertCheckBox;
	Button okButton;

	CC cc;
	boolean showPitchBendRange;
	int pitchBendRange;
	PitchBendRangeListener pitchBendRangeListener;

	public MidiControlDialog(Context context) {
		super(context, R.style.Theme_Dialog);
		requestWindowFeature(Window.FEATURE_NO_TITLE);
		setContentView(R.layout.midicontrol_dialog);
		setCancelable(false);
		setCanceledOnTouchOutside(false);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		titleText = (TextView) findViewById(R.id.titleText);
		pitchBendRangeRow = findViewById(R.id.pitchBendRangeRow);
		pitchBendRangePick = (NumberPicker) findViewById(R.id.pitchBendRangePick);
		controlPick = (NumberPicker) findViewById(R.id.controlPick);
		valueRangeSlider = (RangeSlider) findViewById(R.id.valueRangeSlider);
		invertCheckBox = (CheckBox)findViewById(R.id.invertCheckBox);
		okButton = (Button) findViewById(R.id.okButton);

		Typeface typeface = clientModel.getTypeface(getContext());
		if (typeface != null) {
			okButton.setTypeface(typeface);
		}

		if (showPitchBendRange) {
			titleText.setText("Pitch Bend");
			pitchBendRangeRow.setVisibility(View.VISIBLE);
			pitchBendRangePick.setCurrent(pitchBendRange);
			pitchBendRangePick.setOnChangeListener(new NumberPicker.OnChangedListener() {
				public void onChanged(NumberPicker picker, int oldVal, int newVal) {
					updatePitchBendRange();
				}
			});
		}

		controlPick.setCurrent(cc.cc);
		if (cc.rangeLimited) {
			valueRangeSlider.setMinValue(cc.minLimit);
			valueRangeSlider.setMaxValue(cc.maxLimit);
		}
		valueRangeSlider.setThumb1Value(cc.minRange);
		valueRangeSlider.setThumb2Value(cc.maxRange);
		
		controlPick.setOnChangeListener(new NumberPicker.OnChangedListener() {
			public void onChanged(NumberPicker arg0, int arg1, int arg2) {
				updateCC();
			}
		});
		valueRangeSlider.setOnRangeChangeListener(new RangeSlider.RangeChangeListener() {
			public void rangeChanged(int arg0, int arg1) {
				updateCC();
			}
		});

		invertCheckBox.setChecked(cc.invert);

		okButton.setOnTouchListener(new OnTouchListener() {

			@Override
			public boolean onTouch(View v, MotionEvent event) {
				updateCC();
				updatePitchBendRange();
				MidiControlDialog.this.dismiss();
				MidiControlDialog.this.cancel();
				return true;
			}

		});

		Translator.getTranslator().translate(this.getWindow().getDecorView());
	}

	public void setPitchBendRange(int range, PitchBendRangeListener listener) {
		this.showPitchBendRange = true;
		this.pitchBendRange = range;
		this.pitchBendRangeListener = listener;
		if (pitchBendRangeRow != null) {
			titleText.setText("Pitch Bend");
			pitchBendRangeRow.setVisibility(View.VISIBLE);
			pitchBendRangePick.setCurrent(range);
		}
	}

	public void setCC(CC cc) {
		this.cc = cc;
		if (controlPick != null) {
			controlPick.setCurrent(cc.cc);
			if (cc.rangeLimited) {
				valueRangeSlider.setMinValue(cc.minLimit);
				valueRangeSlider.setMaxValue(cc.maxLimit);
			}
			valueRangeSlider.setThumb1Value(cc.minRange);
			valueRangeSlider.setThumb2Value(cc.maxRange);
		}
	}

	public CC getCC() {
		updateCC();
		return cc;
	}

	public void updateCC() {
		try {
			if (cc != null) {
				cc.cc = controlPick.getCurrent();
				cc.minRange = valueRangeSlider.getThumb1Value();
				cc.maxRange = valueRangeSlider.getThumb2Value();
				cc.invert = invertCheckBox.isChecked();
			}
		} catch (Exception e) {
		}
	}

	private void updatePitchBendRange() {
		try {
			if (showPitchBendRange && pitchBendRangePick != null) {
				pitchBendRange = pitchBendRangePick.getCurrent();
				if (pitchBendRangeListener != null) {
					pitchBendRangeListener.onPitchBendRangeChanged(pitchBendRange);
				}
			}
		} catch (Exception e) {
		}
	}

	@Override
	public void show() {
		super.show();
	}

	@Override
	public void dismiss() {
		super.dismiss();
		lastMidiControlDialog = null;
	}

}
