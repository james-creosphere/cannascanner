package com.zebra.basicintent1;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Optional, searchable Sub Location field.
 *
 * Tapping the field opens a dialog with a filter box above the full, scrollable
 * list. Filtering ignores case, spaces and dashes, so "a05", "a 05" and "A - 05"
 * all find "A - 05". The selection is "" when no sub location is chosen.
 */
public class SubLocationPicker {

    private static final String PLACEHOLDER = "None (optional) - tap to choose";

    private final Activity activity;
    private final TextView field;
    private final List<String> options;
    private String selected = "";

    public SubLocationPicker(Activity activity, TextView field) {
        this.activity = activity;
        this.field = field;
        this.options = Arrays.asList(
            activity.getResources().getStringArray(R.array.sub_location_options));
        render();
        field.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDialog();
            }
        });
    }

    /** The chosen sub location, or "" if none was chosen. */
    public String getSelected() {
        return selected;
    }

    private void render() {
        if (selected.isEmpty()) {
            field.setText(PLACEHOLDER);
            field.setTextColor(0xFF888888);
        } else {
            field.setText(selected);
            field.setTextColor(0xFF000000);
        }
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }

    /** Items whose text starts with the query first, then items that contain it. */
    private List<String> filter(String query) {
        String q = normalize(query);
        if (q.isEmpty()) {
            return new ArrayList<>(options);
        }
        List<String> starts = new ArrayList<>();
        List<String> contains = new ArrayList<>();
        for (String option : options) {
            String n = normalize(option);
            if (n.startsWith(q)) {
                starts.add(option);
            } else if (n.contains(q)) {
                contains.add(option);
            }
        }
        starts.addAll(contains);
        return starts;
    }

    private void showDialog() {
        int pad = (int) (16 * activity.getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, 0);

        final EditText search = new EditText(activity);
        search.setHint("Type to filter, e.g. A 05");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(search, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView empty = new TextView(activity);
        empty.setText("No matching sub locations");
        empty.setPadding(0, pad, 0, pad);
        empty.setVisibility(View.GONE);
        root.addView(empty);

        final ListView list = new ListView(activity);
        list.setFastScrollEnabled(true);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(
            activity, android.R.layout.simple_list_item_1, new ArrayList<>(options));
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle("Sub Location")
            .setView(root)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Clear", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int which) {
                    selected = "";
                    render();
                }
            })
            .create();

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                List<String> matches = filter(s.toString());
                adapter.clear();
                adapter.addAll(matches);
                empty.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
                list.setSelection(0);
            }
        });

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                selected = adapter.getItem(position);
                render();
                dialog.dismiss();
            }
        });

        dialog.show();
        if (dialog.getWindow() != null) {
            // Fill the screen height so the list has room; shrink when the keyboard opens.
            dialog.getWindow().setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        }

        // Scroll to the current choice so it is visible when reopening.
        if (!selected.isEmpty()) {
            int index = options.indexOf(selected);
            if (index >= 0) {
                list.setSelection(index);
            }
        }
    }
}
