package com.sookcha.paper.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothInputDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Bluetooth on/off, the reader's Bluetooth name, paired devices (tap to connect
 * or disconnect a keyboard, headphones or speaker; long-press to unpair) and a scan for new ones.
 * Pairing prompts (confirm a code, enter a PIN, type a code on a keyboard) are
 * answered here, since Android's own pairing dialog only appears over Settings.
 */
public class BluetoothActivity extends Activity {
    private static final int ROW_HEADER = 0, ROW_DEVICE = 1;

    private static final class Row {
        int type;
        String header;
        BluetoothDevice device;
        boolean paired;
    }

    private BluetoothAdapter mAdapter;
    private BluetoothInputDevice mInput;
    private BluetoothA2dp mA2dp;
    private Switch mSwitch;
    private TextView mName;
    private TextView mStatus;
    private final List<Row> mRows = new ArrayList<>();
    private final List<BluetoothDevice> mFound = new ArrayList<>();
    private final Set<String> mConnected = new HashSet<>();
    private final Set<String> mPairingByUs = new HashSet<>();
    private final ListAdapter mListAdapter = new ListAdapter();
    private boolean mUpdatingSwitch;
    private AlertDialog mPairingDialog;

    private final BluetoothProfile.ServiceListener mProfileListener =
            new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile == BluetoothProfile.A2DP) mA2dp = (BluetoothA2dp) proxy;
            else mInput = (BluetoothInputDevice) proxy;
            update();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.A2DP) mA2dp = null;
            else mInput = null;
        }
    };

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (BluetoothDevice.ACTION_FOUND.equals(action) && device != null) {
                if (!contains(mFound, device)) mFound.add(device);
            } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action) && device != null) {
                mConnected.add(device.getAddress());
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action) && device != null) {
                mConnected.remove(device.getAddress());
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action) && device != null) {
                int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE,
                        BluetoothDevice.BOND_NONE);
                if (state != BluetoothDevice.BOND_BONDING) dismissPairing();
                if (state == BluetoothDevice.BOND_BONDED) {
                    mFound.remove(device);
                    if (mPairingByUs.remove(device.getAddress())
                            && (isInput(device) || isAudio(device))) {
                        connect(device);
                    }
                } else if (state == BluetoothDevice.BOND_NONE
                        && mPairingByUs.remove(device.getAddress())) {
                    Toast.makeText(BluetoothActivity.this,
                            getString(R.string.bt_pair_failed, name(device)),
                            Toast.LENGTH_LONG).show();
                }
            } else if (BluetoothDevice.ACTION_PAIRING_REQUEST.equals(action) && device != null) {
                onPairingRequest(device, intent);
            } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0);
                if (state == BluetoothAdapter.STATE_ON) startScan();
                if (state == BluetoothAdapter.STATE_OFF) {
                    mFound.clear();
                    mConnected.clear();
                }
            }
            update();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mAdapter = BluetoothAdapter.getDefaultAdapter();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(12), dp(16), dp(12));
        top.addView(text(getString(R.string.bluetooth), 20),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mSwitch = new Switch(this);
        mSwitch.setOnCheckedChangeListener((b, on) -> {
            if (mUpdatingSwitch || mAdapter == null) return;
            if (on) mAdapter.enable();
            else mAdapter.disable();
        });
        top.addView(mSwitch);
        root.addView(top);
        root.addView(rule(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        mName = text("", 16);
        mName.setPadding(dp(16), dp(12), dp(16), dp(12));
        mName.setOnClickListener(v -> showRenameDialog());
        root.addView(mName);

        mStatus = text("", 16);
        mStatus.setPadding(dp(16), dp(24), dp(16), dp(24));
        root.addView(mStatus);

        ListView list = new ListView(this);
        list.setAdapter(mListAdapter);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setOnItemClickListener((parent, view, position, id) -> onTap(mRows.get(position)));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Row r = mRows.get(position);
            if (r.type != ROW_DEVICE || !r.paired) return false;
            showUnpairMenu(r.device);
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        if (mAdapter != null) {
            mAdapter.getProfileProxy(this, mProfileListener, BluetoothProfile.INPUT_DEVICE);
            mAdapter.getProfileProxy(this, mProfileListener, BluetoothProfile.A2DP);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothAdapter.ACTION_LOCAL_NAME_CHANGED);
        f.addAction(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(BluetoothDevice.ACTION_PAIRING_REQUEST);
        f.addAction(BluetoothInputDevice.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        registerReceiver(mReceiver, f);
        startScan();
        update();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(mReceiver);
        if (mAdapter != null) mAdapter.cancelDiscovery();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (mAdapter != null && mInput != null) {
            mAdapter.closeProfileProxy(BluetoothProfile.INPUT_DEVICE, mInput);
        }
        if (mAdapter != null && mA2dp != null) {
            mAdapter.closeProfileProxy(BluetoothProfile.A2DP, mA2dp);
        }
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.scan).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == 1) {
            mFound.clear();
            startScan();
            update();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- model ----

    private boolean isOn() {
        return mAdapter != null && mAdapter.getState() == BluetoothAdapter.STATE_ON;
    }

    private void startScan() {
        if (!isOn()) return;
        if (mAdapter.isDiscovering()) mAdapter.cancelDiscovery();
        mAdapter.startDiscovery();
    }

    private void update() {
        int state = mAdapter != null ? mAdapter.getState() : BluetoothAdapter.STATE_OFF;
        boolean on = state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_TURNING_ON;
        mUpdatingSwitch = true;
        mSwitch.setChecked(on);
        mSwitch.setEnabled(mAdapter != null);
        mUpdatingSwitch = false;

        mRows.clear();
        if (isOn()) {
            mName.setVisibility(View.VISIBLE);
            mName.setText(getString(R.string.bt_device_name, mAdapter.getName()));
            List<BluetoothDevice> paired = new ArrayList<>(mAdapter.getBondedDevices());
            paired.sort((a, b) -> name(a).compareToIgnoreCase(name(b)));
            if (!paired.isEmpty()) {
                header(getString(R.string.bt_paired));
                for (BluetoothDevice d : paired) device(d, true);
            }
            List<BluetoothDevice> found = new ArrayList<>();
            for (BluetoothDevice d : mFound) {
                if (d.getBondState() != BluetoothDevice.BOND_BONDED) found.add(d);
            }
            header(getString(mAdapter.isDiscovering() ? R.string.bt_searching : R.string.bt_available));
            for (BluetoothDevice d : found) device(d, false);
            mStatus.setVisibility(View.GONE);
        } else {
            mName.setVisibility(View.GONE);
            mStatus.setVisibility(View.VISIBLE);
            mStatus.setText(state == BluetoothAdapter.STATE_TURNING_ON ? R.string.bt_turning_on
                    : R.string.bt_turned_off);
        }
        mListAdapter.notifyDataSetChanged();
    }

    private void header(String title) {
        Row r = new Row();
        r.type = ROW_HEADER;
        r.header = title;
        mRows.add(r);
    }

    private void device(BluetoothDevice d, boolean paired) {
        Row r = new Row();
        r.type = ROW_DEVICE;
        r.device = d;
        r.paired = paired;
        mRows.add(r);
    }

    private static boolean contains(List<BluetoothDevice> list, BluetoothDevice d) {
        for (BluetoothDevice x : list) if (x.getAddress().equals(d.getAddress())) return true;
        return false;
    }

    static String name(BluetoothDevice d) {
        String n = d.getAliasName();
        if (TextUtils.isEmpty(n)) n = d.getName();
        return TextUtils.isEmpty(n) ? d.getAddress() : n;
    }

    private static boolean isInput(BluetoothDevice d) {
        BluetoothClass c = d.getBluetoothClass();
        return c != null && c.getMajorDeviceClass() == BluetoothClass.Device.Major.PERIPHERAL;
    }

    private static boolean isAudio(BluetoothDevice d) {
        BluetoothClass c = d.getBluetoothClass();
        return c != null && (c.getMajorDeviceClass() == BluetoothClass.Device.Major.AUDIO_VIDEO
                || c.hasService(BluetoothClass.Service.RENDER));
    }

    /** Connection state through the profile this device is used with. */
    private int profileState(BluetoothDevice d) {
        if (isAudio(d)) {
            return mA2dp != null ? mA2dp.getConnectionState(d) : BluetoothProfile.STATE_DISCONNECTED;
        }
        return mInput != null ? mInput.getConnectionState(d) : BluetoothProfile.STATE_DISCONNECTED;
    }

    private String summary(BluetoothDevice d, boolean paired) {
        if (d.getBondState() == BluetoothDevice.BOND_BONDING) return getString(R.string.bt_pairing);
        if (!paired) {
            return getString(isAudio(d) ? R.string.bt_kind_audio
                    : isInput(d) ? R.string.bt_kind_input : R.string.bt_kind_other);
        }
        if (isInput(d) || isAudio(d)) {
            switch (profileState(d)) {
                case BluetoothProfile.STATE_CONNECTED: return getString(R.string.bt_connected);
                case BluetoothProfile.STATE_CONNECTING: return getString(R.string.bt_connecting);
                default: return getString(R.string.bt_not_connected);
            }
        }
        return getString(d.isConnected() ? R.string.bt_connected
                : R.string.bt_paired_short);
    }

    // ---- actions ----

    private void onTap(Row r) {
        if (r.type != ROW_DEVICE) return;
        BluetoothDevice d = r.device;
        if (!r.paired) {
            if (d.getBondState() == BluetoothDevice.BOND_BONDING) return;
            mAdapter.cancelDiscovery();
            mPairingByUs.add(d.getAddress());
            if (!d.createBond()) {
                mPairingByUs.remove(d.getAddress());
                Toast.makeText(this, getString(R.string.bt_pair_failed, name(d)),
                        Toast.LENGTH_LONG).show();
            }
        } else if (isInput(d) || isAudio(d)) {
            if (profileState(d) == BluetoothProfile.STATE_CONNECTED) {
                if (isAudio(d)) {
                    if (mA2dp != null) mA2dp.disconnect(d);
                } else if (mInput != null) {
                    mInput.disconnect(d);
                }
            } else {
                connect(d);
            }
        } else {
            showUnpairMenu(d);
        }
        update();
    }

    private void connect(BluetoothDevice d) {
        boolean ok = isAudio(d) ? mA2dp != null && mA2dp.connect(d)
                : mInput != null && mInput.connect(d);
        if (!ok) {
            Toast.makeText(this, getString(R.string.bt_connect_failed, name(d)),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showUnpairMenu(BluetoothDevice d) {
        new AlertDialog.Builder(this).setTitle(name(d))
                .setItems(new String[] { getString(R.string.bt_unpair) }, (dlg, which) -> {
                    d.removeBond();
                    update();
                })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void showRenameDialog() {
        if (!isOn()) return;
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setText(mAdapter.getName());
        name.setSelection(name.getText().length());
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this).setTitle(R.string.bt_rename).setView(box)
                .setPositiveButton(R.string.ok, (dlg, w) -> {
                    String n = name.getText().toString().trim();
                    if (!n.isEmpty()) mAdapter.setName(n);
                    update();
                })
                .setNegativeButton(R.string.cancel, null).show();
        name.requestFocus();
    }

    // ---- pairing prompts ----

    private void onPairingRequest(BluetoothDevice d, Intent intent) {
        int variant = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT,
                BluetoothDevice.ERROR);
        int key = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, BluetoothDevice.ERROR);
        dismissPairing();
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(name(d));
        switch (variant) {
            case BluetoothDevice.PAIRING_VARIANT_PIN:
            case BluetoothDevice.PAIRING_VARIANT_PIN_16_DIGITS:
            case BluetoothDevice.PAIRING_VARIANT_PASSKEY: {
                boolean passkey = variant == BluetoothDevice.PAIRING_VARIANT_PASSKEY;
                EditText pin = new EditText(this);
                pin.setSingleLine();
                pin.setInputType(InputType.TYPE_CLASS_NUMBER);
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(dp(24), dp(8), dp(24), 0);
                box.addView(text(getString(R.string.bt_enter_pin), 16));
                box.addView(pin);
                b.setView(box).setPositiveButton(R.string.bt_pair, (dlg, w) -> {
                    String s = pin.getText().toString();
                    if (passkey) {
                        try {
                            d.setPasskey(Integer.parseInt(s));
                        } catch (NumberFormatException e) {
                            d.cancelPairingUserInput();
                        }
                    } else {
                        d.setPin(BluetoothDevice.convertPinToBytes(s));
                    }
                });
                break;
            }
            case BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION:
                b.setMessage(getString(R.string.bt_confirm_code, String.format(Locale.ROOT, "%06d", key)))
                        .setPositiveButton(R.string.bt_pair, (dlg, w) -> d.setPairingConfirmation(true));
                break;
            case BluetoothDevice.PAIRING_VARIANT_CONSENT:
                b.setMessage(R.string.bt_consent)
                        .setPositiveButton(R.string.bt_pair, (dlg, w) -> d.setPairingConfirmation(true));
                break;
            case BluetoothDevice.PAIRING_VARIANT_DISPLAY_PASSKEY:
                b.setMessage(getString(R.string.bt_type_code, String.format(Locale.ROOT, "%06d", key)));
                break;
            case BluetoothDevice.PAIRING_VARIANT_DISPLAY_PIN:
                b.setMessage(getString(R.string.bt_type_code, String.format(Locale.ROOT, "%04d", key)));
                break;
            default:
                return;
        }
        b.setNegativeButton(R.string.cancel, (dlg, w) -> d.cancelPairingUserInput());
        mPairingDialog = b.show();
    }

    private void dismissPairing() {
        if (mPairingDialog != null && mPairingDialog.isShowing()) mPairingDialog.dismiss();
        mPairingDialog = null;
    }

    // ---- list rows ----

    private class ListAdapter extends BaseAdapter {
        @Override public int getCount() { return mRows.size(); }
        @Override public Object getItem(int position) { return mRows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return mRows.get(position).type; }
        @Override public boolean isEnabled(int position) { return mRows.get(position).type == ROW_DEVICE; }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            Row r = mRows.get(position);
            if (r.type == ROW_HEADER) {
                TextView h = convert != null ? (TextView) convert : text("", 14);
                h.setPadding(dp(16), dp(16), dp(16), dp(4));
                h.setTextColor(0xFF444444);
                h.setText(r.header);
                return h;
            }
            LinearLayout row;
            TextView name, summary;
            if (convert == null) {
                row = new LinearLayout(BluetoothActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                name = text("", 18);
                summary = text("", 14);
                summary.setTextColor(0xFF444444);
                row.addView(name);
                row.addView(summary);
            } else {
                row = (LinearLayout) convert;
                name = (TextView) row.getChildAt(0);
                summary = (TextView) row.getChildAt(1);
            }
            name.setText(name(r.device));
            summary.setText(summary(r.device, r.paired));
            return row;
        }
    }

    private View rule() {
        View v = new View(this);
        v.setBackgroundColor(Color.BLACK);
        return v;
    }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.BLACK);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
