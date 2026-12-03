package com.zebra.basicintent1;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.support.v4.content.FileProvider;
import android.support.v7.app.AppCompatActivity;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import android.os.Environment;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class AuditScanActivity extends AppCompatActivity {

    private static final String TAG = "AuditScanActivity";
    
    // DataWedge constants
    private static final String ACTION_DATAWEDGE = "com.symbol.datawedge.api.ACTION";
    
    // Intent action for receiving scans
    private static final String SCAN_ACTION = "com.zebra.cannascanner.SCAN";
    private static final String PROFILE_NAME = "CannaScanner";
    
    // Email recipient for audit reports
    private static final String REPORT_EMAIL = "385501f8.NECraftCultivators.com@amer.teams.ms";

    private String userName;
    private String room;
    private String subLocation;
    private String auditMode;
    private boolean isSpeedMode;
    private boolean isWeightTareMode;
    private List<ScanItem> scanItems;
    private ScanItemAdapter adapter;
    private TextView tvUserName;
    private TextView tvScanCount;
    private TextView tvInstructions;
    private ListView lvScans;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_audit_scan);

        userName = getIntent().getStringExtra("USER_NAME");
        room = getIntent().getStringExtra("ROOM");
        subLocation = getIntent().getStringExtra("SUB_LOCATION");
        if (subLocation == null) {
            subLocation = "";
        }
        auditMode = getIntent().getStringExtra(MainActivity.EXTRA_AUDIT_MODE);
        if (auditMode == null) {
            auditMode = MainActivity.MODE_WEIGHT;
        }
        isSpeedMode = MainActivity.MODE_SPEED.equals(auditMode);
        isWeightTareMode = MainActivity.MODE_WEIGHT_TARE.equals(auditMode);

        // Set title based on mode
        if (isSpeedMode) {
            setTitle("Audit-Speed Session");
        } else if (isWeightTareMode) {
            setTitle("Weight & Tare Inventory");
        } else {
            setTitle("Audit-Weight Session");
        }

        scanItems = new ArrayList<>();

        tvUserName = findViewById(R.id.tvUserName);
        tvScanCount = findViewById(R.id.tvScanCount);
        tvInstructions = findViewById(R.id.tvInstructions);
        lvScans = findViewById(R.id.lvScans);
        Button btnReset = findViewById(R.id.btnReset);
        Button btnSubmit = findViewById(R.id.btnSubmit);

        tvUserName.setText("Auditor: " + userName + " | Room: " + room
            + (subLocation.isEmpty() ? "" : " | Sub: " + subLocation));
        updateScanCount();

        // Update instructions based on mode
        if (isSpeedMode) {
            tvInstructions.setText("Speed mode: Scan barcodes rapidly (no weight entry)");
        } else if (isWeightTareMode) {
            tvInstructions.setText("Scan a barcode, then enter its weight and tare");
        } else {
            tvInstructions.setText("Scan a barcode to add it to the audit list");
        }

        adapter = new ScanItemAdapter(this, scanItems);
        lvScans.setAdapter(adapter);

        btnReset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (scanItems.isEmpty()) {
                    Toast.makeText(AuditScanActivity.this, "Nothing to reset", Toast.LENGTH_SHORT).show();
                    return;
                }
                
                new AlertDialog.Builder(AuditScanActivity.this)
                    .setTitle("Reset Audit")
                    .setMessage("Are you sure you want to clear all " + scanItems.size() + " scans?")
                    .setPositiveButton("Reset", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            scanItems.clear();
                            adapter.notifyDataSetChanged();
                            updateScanCount();
                            Toast.makeText(AuditScanActivity.this, "Audit reset", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            }
        });

        btnSubmit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (scanItems.isEmpty()) {
                    Toast.makeText(AuditScanActivity.this, "No scans to submit", Toast.LENGTH_SHORT).show();
                    return;
                }
                
                // Export CSV first
                final String csvFileName = exportToCsvAndGetFilename();
                
                // Then upload to Airtable
                uploadToAirtableWithCallback(csvFileName);
            }
        });

        // Setup DataWedge profile
        setupDataWedge();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerScanReceiver();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(scanReceiver);
        } catch (IllegalArgumentException e) {
            // Receiver not registered
        }
    }

    private void registerScanReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        filter.addAction(SCAN_ACTION);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(scanReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(scanReceiver, filter);
        }
        
        Log.d(TAG, "Scan receiver registered for action: " + SCAN_ACTION);
    }

    private void setupDataWedge() {
        // Step 1: Create profile if it doesn't exist
        sendDataWedgeCommand("com.symbol.datawedge.api.CREATE_PROFILE", PROFILE_NAME);
        
        // Step 2: Configure the profile
        Bundle profileConfig = new Bundle();
        profileConfig.putString("PROFILE_NAME", PROFILE_NAME);
        profileConfig.putString("PROFILE_ENABLED", "true");
        profileConfig.putString("CONFIG_MODE", "UPDATE");
        
        // Associate with this app's package
        Bundle appConfig = new Bundle();
        appConfig.putString("PACKAGE_NAME", getPackageName());
        appConfig.putStringArray("ACTIVITY_LIST", new String[]{"*"});
        profileConfig.putParcelableArray("APP_LIST", new Bundle[]{appConfig});
        
        sendDataWedgeCommand("com.symbol.datawedge.api.SET_CONFIG", profileConfig);
        
        // Step 3: Configure barcode input
        Bundle barcodeConfig = new Bundle();
        barcodeConfig.putString("PROFILE_NAME", PROFILE_NAME);
        barcodeConfig.putString("PROFILE_ENABLED", "true");
        barcodeConfig.putString("CONFIG_MODE", "UPDATE");
        
        Bundle barcodePlugin = new Bundle();
        barcodePlugin.putString("PLUGIN_NAME", "BARCODE");
        barcodePlugin.putString("RESET_CONFIG", "true");
        
        Bundle barcodeProps = new Bundle();
        barcodeProps.putString("scanner_input_enabled", "true");
        barcodePlugin.putBundle("PARAM_LIST", barcodeProps);
        
        barcodeConfig.putBundle("PLUGIN_CONFIG", barcodePlugin);
        sendDataWedgeCommand("com.symbol.datawedge.api.SET_CONFIG", barcodeConfig);
        
        // Step 4: Configure intent output
        Bundle intentConfig = new Bundle();
        intentConfig.putString("PROFILE_NAME", PROFILE_NAME);
        intentConfig.putString("PROFILE_ENABLED", "true");
        intentConfig.putString("CONFIG_MODE", "UPDATE");
        
        Bundle intentPlugin = new Bundle();
        intentPlugin.putString("PLUGIN_NAME", "INTENT");
        intentPlugin.putString("RESET_CONFIG", "true");
        
        Bundle intentProps = new Bundle();
        intentProps.putString("intent_output_enabled", "true");
        intentProps.putString("intent_action", SCAN_ACTION);
        intentProps.putString("intent_category", "android.intent.category.DEFAULT");
        intentProps.putString("intent_delivery", "2"); // Broadcast
        intentPlugin.putBundle("PARAM_LIST", intentProps);
        
        intentConfig.putBundle("PLUGIN_CONFIG", intentPlugin);
        sendDataWedgeCommand("com.symbol.datawedge.api.SET_CONFIG", intentConfig);
        
        // Step 5: Disable keystroke output
        Bundle keystrokeConfig = new Bundle();
        keystrokeConfig.putString("PROFILE_NAME", PROFILE_NAME);
        keystrokeConfig.putString("PROFILE_ENABLED", "true");
        keystrokeConfig.putString("CONFIG_MODE", "UPDATE");
        
        Bundle keystrokePlugin = new Bundle();
        keystrokePlugin.putString("PLUGIN_NAME", "KEYSTROKE");
        keystrokePlugin.putString("RESET_CONFIG", "true");
        
        Bundle keystrokeProps = new Bundle();
        keystrokeProps.putString("keystroke_output_enabled", "false");
        keystrokePlugin.putBundle("PARAM_LIST", keystrokeProps);
        
        keystrokeConfig.putBundle("PLUGIN_CONFIG", keystrokePlugin);
        sendDataWedgeCommand("com.symbol.datawedge.api.SET_CONFIG", keystrokeConfig);
        
        Log.d(TAG, "DataWedge profile '" + PROFILE_NAME + "' configured");
    }

    private void sendDataWedgeCommand(String extraName, String extraValue) {
        Intent intent = new Intent();
        intent.setAction(ACTION_DATAWEDGE);
        intent.putExtra(extraName, extraValue);
        sendBroadcast(intent);
    }

    private void sendDataWedgeCommand(String extraName, Bundle extraValue) {
        Intent intent = new Intent();
        intent.setAction(ACTION_DATAWEDGE);
        intent.putExtra(extraName, extraValue);
        sendBroadcast(intent);
    }

    private BroadcastReceiver scanReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            Log.d(TAG, "Received broadcast with action: " + action);
            
            // Log all extras for debugging
            Bundle extras = intent.getExtras();
            if (extras != null) {
                for (String key : extras.keySet()) {
                    Log.d(TAG, "  Extra: " + key + " = " + extras.get(key));
                }
            }
            
            if (SCAN_ACTION.equals(action)) {
                // Try multiple possible keys for barcode data
                String barcodeData = intent.getStringExtra("com.symbol.datawedge.data_string");
                
                if (barcodeData == null) {
                    barcodeData = intent.getStringExtra(
                        getResources().getString(R.string.datawedge_intent_key_data));
                }
                
                Log.d(TAG, "Barcode data: " + barcodeData);
                
                if (barcodeData != null && !barcodeData.isEmpty()) {
                    handleScan(barcodeData);
                } else {
                    Toast.makeText(AuditScanActivity.this, 
                        "Scan received but no data found", Toast.LENGTH_SHORT).show();
                }
            }
        }
    };

    private void handleScan(final String barcodeData) {
        if (isSpeedMode) {
            // Speed mode: add directly without weight dialog
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addScanItem(barcodeData, "");
                }
            });
        } else if (isWeightTareMode) {
            showWeightTareDialog(barcodeData);
        } else {
            // Weight mode: show dialog to enter weight
            showWeightDialog(barcodeData);
        }
    }

    /** Weight & Tare mode: both values are required before the scan is added. */
    private void showWeightTareDialog(final String barcodeData) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                View dialogView = getLayoutInflater().inflate(R.layout.dialog_weight_tare_input, null);
                final EditText etWeight = dialogView.findViewById(R.id.etWeight);
                final EditText etTare = dialogView.findViewById(R.id.etTare);

                final AlertDialog dialog = new AlertDialog.Builder(AuditScanActivity.this)
                    .setTitle("Scanned: " + barcodeData)
                    .setView(dialogView)
                    // Listener set after show() so an invalid entry keeps the dialog open
                    .setPositiveButton("Save", null)
                    .setNegativeButton("Discard Scan", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            Toast.makeText(AuditScanActivity.this,
                                "Discarded: " + barcodeData, Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setCancelable(false)
                    .create();

                final Runnable save = new Runnable() {
                    @Override
                    public void run() {
                        String weight = etWeight.getText().toString().trim();
                        String tare = etTare.getText().toString().trim();
                        if (!isValidNumber(weight)) {
                            etWeight.setError("Weight is required");
                            etWeight.requestFocus();
                            return;
                        }
                        if (!isValidNumber(tare)) {
                            etTare.setError("Tare is required");
                            etTare.requestFocus();
                            return;
                        }
                        addScanItem(barcodeData, weight, tare);
                        dialog.dismiss();
                    }
                };

                etTare.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                    @Override
                    public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                        if (actionId == EditorInfo.IME_ACTION_DONE) {
                            save.run();
                            return true;
                        }
                        return false;
                    }
                });

                if (dialog.getWindow() != null) {
                    dialog.getWindow().setSoftInputMode(
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
                }
                dialog.show();
                etWeight.requestFocus();
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        save.run();
                    }
                });
            }
        });
    }

    private static boolean isValidNumber(String value) {
        if (value.isEmpty()) {
            return false;
        }
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private void showWeightDialog(final String barcodeData) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                AlertDialog.Builder builder = new AlertDialog.Builder(AuditScanActivity.this);
                builder.setTitle("Scanned: " + barcodeData);

                View dialogView = getLayoutInflater().inflate(R.layout.dialog_weight_input, null);
                final EditText etWeight = dialogView.findViewById(R.id.etWeight);
                builder.setView(dialogView);

                builder.setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String weight = etWeight.getText().toString().trim();
                        addScanItem(barcodeData, weight);
                    }
                });

                builder.setNegativeButton("Skip Weight", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        addScanItem(barcodeData, "");
                    }
                });

                builder.setCancelable(false);
                builder.show();
            }
        });
    }

    private void addScanItem(String barcodeData, String weight) {
        addScanItem(barcodeData, weight, "");
    }

    private void addScanItem(String barcodeData, String weight, String tare) {
        ScanItem item = new ScanItem(barcodeData, weight, userName, room, subLocation);
        item.setTare(tare);
        scanItems.add(0, item); // Add to top of list
        adapter.notifyDataSetChanged();
        updateScanCount();
        
        Log.d(TAG, "Added scan item: " + barcodeData + ", weight: " + weight);
        Toast.makeText(this, "Added: " + barcodeData, Toast.LENGTH_SHORT).show();
    }

    private void updateScanCount() {
        tvScanCount.setText("Scans: " + scanItems.size());
    }

    private String exportToCsvAndGetFilename() {
        if (scanItems.isEmpty()) {
            return null;
        }

        try {
            String timestamp = new SimpleDateFormat("yyyy-MM-dd-HH-mm", Locale.US).format(new Date());
            String safeUserName = userName.replaceAll("[^a-zA-Z0-9]", "_");
            String modePrefix = getAuditType();
            String fileName = modePrefix + "-" + timestamp + "-" + safeUserName + ".csv";
            
            // Save to Downloads folder for easy access
            File exportDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!exportDir.exists()) {
                exportDir.mkdirs();
            }
            
            File file = new File(exportDir, fileName);
            FileWriter writer = new FileWriter(file);
            
            // Write header - different for speed mode (no weight column)
            if (isSpeedMode) {
                writer.append("Timestamp,Barcode,Room,Sub Location,Auditor\n");
            } else if (isWeightTareMode) {
                writer.append("Timestamp,Barcode,Weight (g),Tare (g),Room,Sub Location,Auditor\n");
            } else {
                writer.append("Timestamp,Barcode,Weight (g),Room,Sub Location,Auditor\n");
            }
            
            // Write data (in reverse order so oldest first)
            for (int i = scanItems.size() - 1; i >= 0; i--) {
                ScanItem item = scanItems.get(i);
                if (isSpeedMode) {
                    writer.append(escapeForCsv(item.getTimestamp()));
                    writer.append(",");
                    writer.append(escapeForCsv(item.getBarcodeData()));
                    writer.append(",");
                    writer.append(escapeForCsv(item.getRoom()));
                    writer.append(",");
                    writer.append(escapeForCsv(item.getSubLocation()));
                    writer.append(",");
                    writer.append(escapeForCsv(item.getUserName()));
                } else if (isWeightTareMode) {
                    writer.append(escapeForCsv(item.getTimestamp())).append(",");
                    writer.append(escapeForCsv(item.getBarcodeData())).append(",");
                    writer.append(escapeForCsv(item.getWeight())).append(",");
                    writer.append(escapeForCsv(item.getTare())).append(",");
                    writer.append(escapeForCsv(item.getRoom())).append(",");
                    writer.append(escapeForCsv(item.getSubLocation())).append(",");
                    writer.append(escapeForCsv(item.getUserName()));
                } else {
                    writer.append(item.toCsvRow());
                }
                writer.append("\n");
            }
            
            writer.flush();
            writer.close();

            // Show success with file location
            Toast.makeText(this, "Saved to Downloads: " + fileName, Toast.LENGTH_LONG).show();
            
            return fileName;
            
        } catch (IOException e) {
            Toast.makeText(this, "Error exporting: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return null;
        }
    }

    private String escapeForCsv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private void shareFile(File file) {
        Uri uri = FileProvider.getUriForFile(this, 
            getPackageName() + ".fileprovider", file);
        
        // Create email intent with pre-filled recipient
        Intent emailIntent = new Intent(Intent.ACTION_SEND);
        emailIntent.setType("message/rfc822");
        emailIntent.putExtra(Intent.EXTRA_EMAIL, new String[]{REPORT_EMAIL});
        emailIntent.putExtra(Intent.EXTRA_SUBJECT, "Audit Report: " + file.getName());
        emailIntent.putExtra(Intent.EXTRA_TEXT, "Please find attached the audit report.\n\nAuditor: " + userName + "\nItems scanned: " + scanItems.size());
        emailIntent.putExtra(Intent.EXTRA_STREAM, uri);
        emailIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        
        try {
            startActivity(Intent.createChooser(emailIntent, "Send Audit Report"));
        } catch (android.content.ActivityNotFoundException e) {
            // Fallback to generic share if no email app
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/csv");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, "Export Audit CSV"));
        }
    }

    /** Audit type sent to Airtable and used as the CSV filename prefix. */
    private String getAuditType() {
        if (isSpeedMode) {
            return "AUDIT-SPEED";
        } else if (isWeightTareMode) {
            return "AUDIT-WEIGHT-TARE";
        }
        return "AUDIT-WEIGHT";
    }

    private void uploadToAirtableWithCallback(final String csvFileName) {
        final AirtableConfig config = new AirtableConfig(this);
        final AuditLogManager logManager = new AuditLogManager(this);
        final String auditType = getAuditType();
        final String auditId = logManager.generateId();
        final String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        
        // Create audit log entry
        final AuditLog auditLog = new AuditLog(
            auditId,
            auditType,
            userName,
            room,
            timestamp,
            csvFileName,
            scanItems.size(),
            AuditLog.UploadStatus.PENDING,
            new ArrayList<>(scanItems)
        );
        auditLog.setSubLocation(subLocation);
        
        if (!config.shouldUpload()) {
            Log.d(TAG, "Airtable upload disabled or not configured");
            // Save as uploaded since Airtable is not configured
            auditLog.setUploadStatus(AuditLog.UploadStatus.UPLOADED);
            auditLog.setScanItems(new ArrayList<ScanItem>()); // Clear items to save space
            logManager.saveAuditLog(auditLog);
            Toast.makeText(this, "Submitted successfully", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        if (scanItems.isEmpty()) {
            finish();
            return;
        }

        // Save log as pending before upload attempt
        logManager.saveAuditLog(auditLog);
        
        AirtableUploader uploader = new AirtableUploader(
            config.getApiKey(),
            config.getBaseId(),
            config.getTableName()
        );

        uploader.uploadScans(scanItems, auditType, new AirtableUploader.UploadCallback() {
            @Override
            public void onSuccess(final int recordCount) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        logManager.updateUploadStatus(auditId, AuditLog.UploadStatus.UPLOADED, null);
                        Toast.makeText(AuditScanActivity.this,
                            "Uploaded " + recordCount + " records to Airtable",
                            Toast.LENGTH_SHORT).show();
                        finish();
                    }
                });
            }

            @Override
            public void onError(final String error) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        logManager.updateUploadStatus(auditId, AuditLog.UploadStatus.FAILED, error);
                        String fileName = csvFileName != null ? csvFileName : "the CSV file";
                        new AlertDialog.Builder(AuditScanActivity.this)
                            .setTitle("Airtable Upload Failed")
                            .setMessage("Airtable upload failed, please upload CSV manually:\n\n" + fileName + "\n\nYou can retry from the Audit Log screen.")
                            .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    finish();
                                }
                            })
                            .setCancelable(false)
                            .show();
                    }
                });
            }
        });
    }
}
