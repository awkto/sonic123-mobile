package org.eukaryot.sonic3air;

import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.Log;
import android.os.Build;					// sonic123
import android.view.KeyEvent;				// sonic123
import android.view.View;					// sonic123
import android.view.WindowInsets;			// sonic123
import android.widget.RelativeLayout;		// sonic123

import org.libsdl.app.SDLActivity;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;


// TODO: Create a new package in Oxygen (not S3AIR) with a base class for the more general declarations and functions
public class GameActivity extends SDLActivity
{
	// Static native methods
	public static native void receivedRomContent(boolean success, byte[] data);
	public static native void receivedFileContent(boolean success, byte[] data, String path);
	public static native void setExternalTouchControls(boolean enabled);	// sonic123
	public static native void grantedFolderAccess(boolean success, String path);


	// Active instance of this class, needed for communication with IntentReceiverActivity
	public static GameActivity instance = null;

	private static byte[] mRomContent = null;
	private static byte[] mFileExportContent = null;
	private static String mFileExportName = null;

	private final static int REQUEST_CODE_ROM_FILE_SELECTION = 0xee01;
	private final static int REQUEST_CODE_FILE_SELECTION     = 0xee02;
	private final static int REQUEST_CODE_FILE_EXPORT        = 0xee03;
	private final static int REQUEST_CODE_FOLDER_SELECTION   = 0xee04;


	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);

		// Set as instance, so that it can be queried by IntentReceiverActivity
		instance = this;

		// Create the external files directory (and mods inside), and make sure it shows up when accessing the directory structure from a PC
		File path = new File(getExternalFilesDir(null).getAbsoluteFile(), "mods");   // Using just any file name that will be created anyways
		if (!path.exists())
		{
			Log.i("oxygen", "Creating files and mods directory: " + path.getAbsolutePath());
			path.mkdirs();

			// Performing a media scan is needed
			MediaScannerConnection.scanFile(this, new String[] { path.toString() }, null, null);
		}

		if (null != getIntent().getType())
		{
			Log.i("oxygen", "Create: Got an intent: type = " + getIntent().getType() + ", data = " + getIntent().getData());

			// Check the intent, in case this activity was created by the IntentReceiverActivity
			if (getIntent().getType().equals("application/octet-stream"))
			{
				mRomContent = readFileContentsFromUri(getIntent().getData(), getContentResolver(), 0x400000);
			}
		}

		sonic123SetupLayout();	// sonic123
		if (mSurface != null)
			mSonic123MenuHost = Sonic123Menu.attach(this, mSurface);	// sonic123 (#9): started from the Sonic Classics menu
	}

	private dev.awkto.sonic123.menu.GameMenuHost mSonic123MenuHost = null;	// sonic123 (#9)


	// sonic123: portrait layout. In portrait the game is a 16:9 band at the top and our own touch controls fill
	// the area below it (A.I.R.'s built-in overlay is switched off then); in landscape the game fills the screen
	// with A.I.R.'s overlay as before. The orientation follows the device by default (Sonic123Settings).
	private Sonic123TouchControls mSonic123Controls = null;
	private Sonic123FeatureButtons mSonic123Landscape = null;	// sonic123 #6 #7: FF / ZOOM pills in landscape
	private String mSonic123LastLayout = "";
	private int mSonic123ExternalControls = -1;

	private void sonic123SetupLayout()
	{
		if (mLayout == null || mSurface == null)
			return;		// SDL failed to start (e.g. broken libraries)
		setRequestedOrientation(Sonic123Settings.requestedOrientation(this));
		mLayout.setBackgroundColor(0xFF000000);
		mSonic123Controls = new Sonic123TouchControls(this, () -> Sonic123Settings.showOrientationDialog(this,
			() -> setRequestedOrientation(Sonic123Settings.requestedOrientation(this))));
		mSonic123Controls.setVisibility(View.GONE);
		mLayout.addView(mSonic123Controls, new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, 0));
		mSonic123Controls.setMapListener(this::sonic123OpenMap);
		mSonic123Landscape = new Sonic123FeatureButtons(this);
		mSonic123Landscape.setMapListener(this::sonic123OpenMap);
		mSonic123Landscape.setVisibility(View.GONE);
		mLayout.addView(mSonic123Landscape, new RelativeLayout.LayoutParams(0, 0));
		mLayout.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> mLayout.post(this::sonic123ApplyLayout));
	}

	private void sonic123ApplyLayout()
	{
		if (mLayout == null || mSurface == null || mSonic123Controls == null)
			return;
		final int w = mLayout.getWidth(), h = mLayout.getHeight();
		if (w <= 0 || h <= 0)
			return;
		final boolean portrait = (h > w);

		int top = 0, bottom = 0;
		if (Build.VERSION.SDK_INT >= 23)
		{
			WindowInsets insets = mLayout.getRootWindowInsets();
			if (insets != null)
			{
				top = insets.getSystemWindowInsetTop();
				bottom = insets.getSystemWindowInsetBottom();
				if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null)
					top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
			}
		}

		final String key = w + "x" + h + ":" + top + ":" + bottom;
		if (!key.equals(mSonic123LastLayout))
		{
			mSonic123LastLayout = key;
			RelativeLayout.LayoutParams sp, cp;
			if (portrait)
			{
				final int band = Math.round(w * 9f / 16f);
				sp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, band);
				sp.topMargin = top;
				cp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, Math.max(0, h - top - band - bottom));
				cp.topMargin = top + band;
				mSonic123Controls.setVisibility(View.VISIBLE);
				mSonic123Landscape.releaseAll();
				mSonic123Landscape.setVisibility(View.GONE);
			}
			else
			{
				sp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT);
				cp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, 0);
				mSonic123Controls.releaseAll();
				mSonic123Controls.setVisibility(View.GONE);

				// Small FF / ZOOM pills at the top centre of the game
				RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(
					Sonic123FeatureButtons.preferredWidth(this), Sonic123FeatureButtons.preferredHeight(this));
				lp.addRule(RelativeLayout.CENTER_HORIZONTAL);
				lp.topMargin = top;
				mSonic123Landscape.setLayoutParams(lp);
				mSonic123Landscape.setVisibility(View.VISIBLE);
				mSonic123Landscape.bringToFront();
			}
			mSurface.setLayoutParams(sp);
			mSonic123Controls.setLayoutParams(cp);
		}

		if (mSonic123ExternalControls != (portrait ? 1 : 0))
		{
			mSonic123ExternalControls = portrait ? 1 : 0;
			setExternalTouchControls(portrait);
		}
	}

	// sonic123: level map (#10). The MAP buttons or a gamepad's Select button open it in a level; it covers the whole
	// screen (game paused) until X, Back or gamepad B / Select close it.
	private Sonic123MapView mSonic123Map = null;

	public void sonic123OpenMap()
	{
		if (mLayout == null || (mSonic123Map != null && !mSonic123Map.isClosed()) || !Sonic123MapView.isAvailable())
			return;
		if (mSonic123Controls != null) mSonic123Controls.releaseAll();
		if (mSonic123Landscape != null) mSonic123Landscape.releaseAll();
		mSonic123Map = new Sonic123MapView(this, () -> {
			mSonic123Map = null;
			if (mSurface != null) mSurface.requestFocus();
		});
		mLayout.addView(mSonic123Map, new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
		mSonic123Map.bringToFront();
		mSonic123Map.requestFocus();
		mSonic123Map.requestApplyInsets();
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event)
	{
		if (mSonic123Map != null && !mSonic123Map.isClosed())
			return mSonic123Map.handleKey(event);		// Nothing reaches the game while the map is open
		if (mSonic123MenuHost != null && mSonic123MenuHost.dispatchKey(event))
			return true;		// sonic123 (#9): Back opens / closes the menu's pause sheet
		if (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_SELECT && Sonic123MapView.isAvailable())
		{
			if (event.getAction() == KeyEvent.ACTION_UP)
				sonic123OpenMap();
			return true;
		}
		return super.dispatchKeyEvent(event);
	}

	// sonic123: SDL asks for an orientation when the game window is created; use the app setting instead
	@Override
	public void setOrientationBis(int w, int h, boolean resizable, String hint)
	{
		setRequestedOrientation(Sonic123Settings.requestedOrientation(this));
	}

	@Override
	protected void onResume()
	{
		super.onResume();
		if (mSonic123MenuHost != null)
			mSonic123MenuHost.onResume();	// sonic123 (#9)
		if (mSonic123Controls != null)
			setRequestedOrientation(Sonic123Settings.requestedOrientation(this));	// sonic123: setting may have changed
	}

	@Override
	protected void onPause()
	{
		super.onPause();
		if (mSonic123MenuHost != null)
			mSonic123MenuHost.onPause();	// sonic123 (#9)
	}

	@Override
	protected void onDestroy()
	{
		instance = null;
		Sonic123MapView.releaseCache();		// sonic123

		// sonic123: if the SDL thread is blocked in a native message box (e.g. "ROM required") while the activity
		// gets destroyed (relaunch on a config change), SDLActivity.onDestroy would wait forever for that thread.
		// Release the box as if it was dismissed, so the thread can see the quit event.
		mSonic123Destroyed = true;
		synchronized (messageboxSelection)
		{
			messageboxSelection.notifyAll();
		}

		super.onDestroy();
	}

	// sonic123: no new message boxes or file dialogs once this activity is being destroyed (the SDL thread may only
	// reach them after the quit event was sent, and would then block the join in SDLActivity.onDestroy again)
	private volatile boolean mSonic123Destroyed = false;

	@Override
	public int messageboxShowMessageBox(int flags, String title, String message, int[] buttonFlags, int[] buttonIds, String[] buttonTexts, int[] colors)
	{
		if (mSonic123Destroyed || isFinishing())
			return -1;
		return super.messageboxShowMessageBox(flags, title, message, buttonFlags, buttonIds, buttonTexts, colors);
	}

	// sonic123: quick start, intent extras "stage" (e.g. aiz1, hcz2, 0x0601) and "char" (sonic, tails, knuckles,
	// sonictails, knucklestails) become the engine arguments -stage= / -char= (see sonic123/QuickStart.h)
	@Override
	protected String[] getArguments()
	{
		java.util.ArrayList<String> args = new java.util.ArrayList<>();
		Intent intent = getIntent();
		String stage = (intent != null) ? intent.getStringExtra("stage") : null;
		String chr = (intent != null) ? intent.getStringExtra("char") : null;
		if (stage != null && stage.matches("[A-Za-z0-9]+"))
		{
			args.add("-stage=" + stage);
			if (chr != null && chr.matches("[A-Za-z&]+"))
				args.add("-char=" + chr);
		}
		for (String a : dev.awkto.sonic123.menu.GameMenuHost.arguments(this))	// sonic123 (#9): the menu's slot / new game
			args.add(a);
		Log.i("oxygen", "sonic123 quick start arguments: " + args);
		return args.toArray(new String[0]);
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent intent)
	{
		super.onActivityResult(requestCode, resultCode, intent);
		Log.i("oxygen", "Got activity result, request code = " + requestCode + ", result code = " + resultCode);

		switch (requestCode)
		{
			case REQUEST_CODE_ROM_FILE_SELECTION:
			{
				if (null != intent && resultCode == RESULT_OK)
				{
					// File selection returned a result
					Uri uri = intent.getData();
					Log.i("oxygen", "ROM path from intent = " + uri.getPath());
					mRomContent = readFileContentsFromUri(uri, getContentResolver(), 0x400000);
					receivedRomContent(null != mRomContent, mRomContent);
				}
				else
				{
					// File selection got aborted
					receivedRomContent(false, null);
				}
				break;
			}

			case REQUEST_CODE_FILE_SELECTION:
			{
				if (null != intent && resultCode == RESULT_OK)
				{
					// File selection returned a result
					Uri uri = intent.getData();

					// Get the file name (required for Release builds, as "uri.getPath()" gives a wrong file name there)
					String displayName = null;
					{
						String uriString = uri.toString();
						File myFile = new File(uriString);
						String path = myFile.getAbsolutePath();

						if (uriString.startsWith("content://"))
						{
							Cursor cursor = null;
							try
							{
								cursor = getContentResolver().query(uri, null, null, null, null);
								if (cursor != null && cursor.moveToFirst())
								{
									displayName = cursor.getString(cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME));
								}
							}
							finally
							{
								cursor.close();
							}
						}
						else if (uriString.startsWith("file://"))
						{
							displayName = myFile.getName();
						}
						else
						{
							displayName = uri.getPath();
						}
					}

					Log.i("oxygen", "File path from intent = " + uri.getPath());
					Log.i("oxygen", "Display name from intent = " + displayName);
					byte[] fileContent = readFileContentsFromUri(uri, getContentResolver(), 0x40000000);    // 1 GB file size limit
					receivedFileContent(null != fileContent, fileContent, displayName);
				}
				else
				{
					// File selection got aborted
					receivedFileContent(false, null, "");
				}
				break;
			}

			case REQUEST_CODE_FILE_EXPORT:
			{
				if (null != intent && resultCode == RESULT_OK)
				{
					// Export location selection returned a result
					Uri uri = intent.getData();
					Log.i("oxygen", "Selected export path from intent = " + uri.getPath());

					ContentResolver contentResolver = getContentResolver();
					Uri documentUri = null;
					try
					{
						Uri parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri));
						documentUri = DocumentsContract.createDocument(contentResolver, parentDocumentUri, "application/octet-stream", mFileExportName);
						if (documentUri != null)
						{
							OutputStream out = contentResolver.openOutputStream(documentUri);
							out.write(mFileExportContent);
						}
						else
						{
							Log.i("oxygen", "Failed to write file during export, invalid documentUri");
						}
					}
					catch (Exception e)
					{
						Log.i("oxygen", "Failed to write file during export, with exception: " + e.toString());
					}
				}
				break;
			}

			case REQUEST_CODE_FOLDER_SELECTION:
			{
				if (null != intent && resultCode == RESULT_OK)
				{
					// Folder selection returned a result
					Uri uri = intent.getData();
					Log.i("oxygen", "Selected folder path from intent = " + uri.getPath());
					grantedFolderAccess(true, uri.getPath());
				}
				else
				{
					// Folder selection got aborted
					grantedFolderAccess(false, "");
				}
				break;
			}
		}
	}


	// Meant to be called by IntentReceiverActivity
	public static boolean openRomUri(Uri uri, ContentResolver contentResolver)
	{
		Log.i("oxygen", "ROM path from intent = " + uri.getPath());
		byte[] byteArray = readFileContentsFromUri(uri, contentResolver, 0x400000);
		if (null != byteArray)
		{
			receivedRomContent(true, byteArray);
			return true;
		}
		return false;
	}

	private static byte[] readFileContentsFromUri(Uri uri, ContentResolver contentResolver, int fileSizeLimit)
	{
		try
		{
			// Read file content into a byte array
			InputStream inputStream = contentResolver.openInputStream(uri);
			ByteArrayOutputStream buffer = new ByteArrayOutputStream();
			{
				int bytesWritten = 0;
				int bytesRead = 0;
				byte[] data = new byte[1024];
				while ((bytesRead = inputStream.read(data, 0, data.length)) != -1)
				{
					buffer.write(data, 0, bytesRead);
					bytesWritten += bytesRead;
					if (bytesWritten > fileSizeLimit)
					{
						Log.e("oxygen", "File is too large");
						return null;
					}
				}
				buffer.flush();
			}
			return buffer.toByteArray();
		}
		catch (FileNotFoundException e)
		{
			e.printStackTrace();
		}
		catch (IOException e)
		{
			e.printStackTrace();
		}

		// Error
		return null;
	}


	// Called from C++
	public boolean hasRomFileAlready()
	{
		if (null != mRomContent)
		{
			receivedRomContent(true, mRomContent);
			return true;
		}
		return false;
	}

	// Called from C++
	public void openRomFileSelectionDialog()
	{
		if (mSonic123Destroyed || isFinishing())	// sonic123: see messageboxShowMessageBox
		{
			receivedRomContent(false, null);
			return;
		}
		// Don't actually open the file dialog if we got the ROM content already
		if (null != mRomContent)
		{
			receivedRomContent(true, mRomContent);
			mRomContent = null;     // Ready to reset now
		}
		else
		{
			Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
			intent.addCategory(Intent.CATEGORY_OPENABLE);
			intent.setType("application/octet-stream");
			startActivityForResult(intent, REQUEST_CODE_ROM_FILE_SELECTION);
		}
	}


	// Called from C++
	public void openFileSelectionDialog()
	{
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.setType("*/*");
		startActivityForResult(intent, REQUEST_CODE_FILE_SELECTION);
	}


	// Called from C++
	public void openFileExportDialog(String filename, byte[] content)
	{
		mFileExportName = filename;
		mFileExportContent = content;

		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
		intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
		startActivityForResult(intent, REQUEST_CODE_FILE_EXPORT);
	}


	// Called from C++
	public void openFolderAccessDialog()
	{
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
		startActivityForResult(intent, REQUEST_CODE_FOLDER_SELECTION);
	}


	// Called from C++
	public long startFileDownload(String url, String filename)
	{
		Log.i("oxygen", "Starting download from '" + url + "' to file '" + filename + "'");

		Uri uri = Uri.parse(url);
		DownloadManager.Request request = new DownloadManager.Request(uri);
		request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
		request.setAllowedOverMetered(true);
		request.setDestinationUri(Uri.fromFile(new File(getExternalFilesDir(null).getAbsoluteFile(), filename)));
		request.setVisibleInDownloadsUi(false);     // Only needed until API level 29

		DownloadManager downloadManager = (DownloadManager)getSystemService(Context.DOWNLOAD_SERVICE);
		long downloadId = downloadManager.enqueue(request);
		return downloadId;
	}

	// Called from C++
	public boolean stopFileDownload(long downloadId)
	{
		DownloadManager downloadManager = (DownloadManager)getSystemService(Context.DOWNLOAD_SERVICE);
		return (downloadManager.remove(downloadId) > 0);
	}

	// Called from C++
	public int getDownloadStatus(long downloadId)
	{
		// Return value:
		//  0x00 = Invalid download request
		//  0x01 = Pending download
		//  0x02 = Running
		//  0x04 = Paused
		//  0x08 = Finished successfully
		//  0x10 = Failed
		Cursor cursor = getDownloadCursor(downloadId);
		return (null != cursor) ? cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)) : 0;
	}

	// Called from C++
	public long getDownloadCurrentBytes(long downloadId)
	{
		Cursor cursor = getDownloadCursor(downloadId);
		return (null != cursor) ? cursor.getLong(cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)) : 0;
	}

	// Called from C++
	public long getDownloadTotalBytes(long downloadId)
	{
		Cursor cursor = getDownloadCursor(downloadId);
		return (null != cursor) ? cursor.getLong(cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)) : 0;
	}

	private Cursor getDownloadCursor(long downloadId)
	{
		DownloadManager downloadManager = (DownloadManager)getSystemService(Context.DOWNLOAD_SERVICE);
		Cursor cursor = downloadManager.query(new DownloadManager.Query().setFilterById(downloadId));
		return (cursor.moveToFirst()) ? cursor : null;
	}
}
