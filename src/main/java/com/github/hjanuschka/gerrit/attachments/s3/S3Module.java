// Copyright (C) 2026 Helmut Januschka
// SPDX-License-Identifier: Apache-2.0

package com.github.hjanuschka.gerrit.attachments.s3;

import com.google.gerrit.extensions.registration.DynamicItem;
import com.google.gerrit.server.change.AttachmentStorage;
import com.google.inject.AbstractModule;

public class S3Module extends AbstractModule {
  @Override
  protected void configure() {
    DynamicItem.bind(binder(), AttachmentStorage.class).to(S3Storage.class);
  }
}
