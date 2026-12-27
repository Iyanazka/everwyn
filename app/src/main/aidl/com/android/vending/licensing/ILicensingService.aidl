/*
 * Copyright (C) 2010 The Android Open Source Project. Licensed under the Apache License, Version 2.0.
 * Part of the Google Play License Verification Library: the names and the order of the methods are what Google Play expects.
 */
package com.android.vending.licensing;

import com.android.vending.licensing.ILicenseResultListener;

oneway interface ILicensingService {
  void checkLicense(long nonce, String packageName, in ILicenseResultListener listener);
}
