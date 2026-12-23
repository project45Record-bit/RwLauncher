package com.kdt.mcgui;

import android.content.*;
import android.util.*;

import androidx.core.content.ContextCompat;

import net.kdt.pojavlaunch.R;

public class MineEditText extends androidx.appcompat.widget.AppCompatEditText {
	public MineEditText(Context ctx) {
		this(ctx, null);
	}

	public MineEditText(Context ctx, AttributeSet attrs) {
		super(ctx, attrs);
		init();
	}

	public void init() {
		setBackgroundResource(R.drawable.rw_glass_input);
		setTextColor(ContextCompat.getColor(getContext(), R.color.rw_text_primary));
		setHintTextColor(ContextCompat.getColor(getContext(), R.color.rw_text_hint));
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
		setMinHeight(getResources().getDimensionPixelSize(R.dimen.rw_input_min_height));
		int padding = getResources().getDimensionPixelSize(R.dimen.rw_space_3);
		setPadding(padding, padding, padding, padding);
	}
}
