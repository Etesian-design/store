package com.bompotis.etesian.store

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import com.bompotis.etesian.store.data.github.GithubSource

/** Android backs the files up by itself (res/xml/data_extraction_rules.xml); before that the GitHub token goes to the file that stays. */
class StoreBackup : BackupAgent() {
    override fun onBackup(old: ParcelFileDescriptor?, data: BackupDataOutput?, new: ParcelFileDescriptor?) {}
    override fun onRestore(data: BackupDataInput?, version: Int, new: ParcelFileDescriptor?) {}
    override fun onFullBackup(data: FullBackupDataOutput) {
        GithubSource.secrets(this)
        super.onFullBackup(data)
    }
}
