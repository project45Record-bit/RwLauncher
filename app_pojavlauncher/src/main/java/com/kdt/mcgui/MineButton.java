package com.kdt.mcgui;

import android.content.*;
import android.util.*;

import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import net.kdt.pojavlaunch.R;

public class MineButton extends androidx.appcompat.widget.AppCompatButton {

	public MineButton(Context ctx) {
		this(ctx, null);
	}

	public MineButton(Context ctx, AttributeSet attrs) {
		super(ctx, attrs);
		init();
	}

	public void init() {
		setTypeface(ResourcesCompat.getFont(getContext(), R.font.noto_sans_bold));
		setBackgroundResource(R.drawable.mine_button_background);
		setTextColor(ContextCompat.getColor(getContext(), R.color.rw_text_primary));
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
		setMinHeight(getResources().getDimensionPixelSize(R.dimen.rw_button_min_height));
		int padding = getResources().getDimensionPixelSize(R.dimen.rw_space_4);
		setPaddingRelative(padding, getPaddingTop(), padding, getPaddingBottom());
	}

}
