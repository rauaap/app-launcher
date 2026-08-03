package com.rauaap.applauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;

/**
 * The "open with" chooser, shown when a file is pinned and again whenever its
 * app is changed or forgotten. The choice is remembered per file and does not
 * touch the system-wide default for the type.
 *
 * <p>Enumerating the handlers needs package visibility for {@code ACTION_VIEW};
 * the manifest declares it narrowly rather than taking {@code
 * QUERY_ALL_PACKAGES}.
 */
final class AppPicker {

    /** Notified when the user picks an app or dismisses the dialog. */
    interface Listener {
        void onPicked(ComponentName component);

        void onCancelled();
    }

    private AppPicker() {
    }

    /** A fresh ACTION_VIEW intent for a file, with the flags needed to launch it. */
    static Intent viewIntent(Uri uri, String mime) {
        Intent view = new Intent(Intent.ACTION_VIEW);
        if (TextUtils.isEmpty(mime)) {
            view.setData(uri);
        } else {
            view.setDataAndType(uri, mime);
        }
        // The read grant is this app's; the flag passes it on to whoever opens.
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        return view;
    }

    /** Apps that can open this file. */
    static List<ResolveInfo> handlers(Context context, Uri uri, String mime) {
        return context.getPackageManager()
                .queryIntentActivities(viewIntent(uri, mime), PackageManager.MATCH_DEFAULT_ONLY);
    }

    static ComponentName toComponent(ResolveInfo info) {
        return new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
    }

    /** Shows the chooser for the given candidates. */
    static void showDialog(Activity activity, int titleRes,
                           final List<ResolveInfo> candidates, final Listener listener) {
        AlertDialog dialog = new AlertDialog.Builder(activity, R.style.PickerDialog)
                .setTitle(titleRes)
                .setAdapter(new AppAdapter(activity, candidates), (d, which) ->
                        listener.onPicked(toComponent(candidates.get(which))))
                .setOnCancelListener(d -> listener.onCancelled())
                .create();
        dialog.show();
    }

    /** Row adapter showing each candidate app's icon and label. */
    private static final class AppAdapter extends ArrayAdapter<ResolveInfo> {

        private final PackageManager packageManager;
        private final LayoutInflater inflater;

        AppAdapter(Context context, List<ResolveInfo> items) {
            super(context, 0, items);
            this.packageManager = context.getPackageManager();
            this.inflater = LayoutInflater.from(context);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView != null
                    ? convertView
                    : inflater.inflate(R.layout.item_app_row, parent, false);

            ResolveInfo info = getItem(position);
            if (info != null) {
                ((ImageView) row.findViewById(R.id.app_icon))
                        .setImageDrawable(info.loadIcon(packageManager));
                ((TextView) row.findViewById(R.id.app_label))
                        .setText(info.loadLabel(packageManager));
            }
            return row;
        }
    }
}
