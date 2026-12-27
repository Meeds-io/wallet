/*
 * This file is part of the Meeds project (https://meeds.io/).
 * Copyright (C) 2026 Meeds Association
 * contact@meeds.io
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package io.meeds.wallet.storage.cached;

import io.meeds.wallet.model.Wallet;

import lombok.EqualsAndHashCode;

/**
 * The cache entry of an identity without a wallet. It never leaves
 * {@link CachedAccountStorage}.
 */
@EqualsAndHashCode(callSuper = true)
class NoWallet extends Wallet {

  private static final long serialVersionUID = 1L;

  /**
   * Set when the database was read without a wallet once this entry was in the
   * cache: a wallet committed after that read evicts the entry
   */
  private transient volatile boolean confirmed;

  boolean isConfirmed() {
    return confirmed;
  }

  void confirm() {
    confirmed = true;
  }

}
