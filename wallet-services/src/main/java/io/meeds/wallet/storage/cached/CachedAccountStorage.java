/*
 * This file is part of the Meeds project (https://meeds.io/).
 * Copyright (C) 2020 Meeds Association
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

import io.meeds.common.TransactionCallbacks;
import io.meeds.wallet.dao.WalletAccountBackupDAO;
import io.meeds.wallet.dao.WalletAccountDAO;
import io.meeds.wallet.dao.WalletBlockchainStateDAO;
import io.meeds.wallet.dao.WalletPrivateKeyDAO;
import io.meeds.wallet.model.AddressAlreadyInUseException;
import io.meeds.wallet.model.Wallet;
import io.meeds.wallet.model.WalletCacheKey;
import io.meeds.wallet.model.WalletProvider;

import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.cache.future.FutureExoCache;
import org.exoplatform.commons.cache.future.Loader;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import io.meeds.wallet.storage.WalletStorage;
import org.exoplatform.web.security.codec.CodecInitializer;

public class CachedAccountStorage extends WalletStorage {

  private FutureExoCache<WalletCacheKey, Wallet, WalletRead> walletFutureCache = null;

  private final WalletAccountDAO                             walletAccountDAO;

  public CachedAccountStorage(CacheService cacheService,
                              WalletAccountDAO walletAccountDAO,
                              WalletAccountBackupDAO walletAccountBackupDAO,
                              WalletPrivateKeyDAO privateKeyDAO,
                              WalletBlockchainStateDAO blockchainStateDAO,
                              CodecInitializer codecInitializer) {
    super(walletAccountDAO, walletAccountBackupDAO, privateKeyDAO, blockchainStateDAO, codecInitializer);
    this.walletAccountDAO = walletAccountDAO;

    ExoCache<WalletCacheKey, Wallet> walletCache = cacheService.getCacheInstance("wallet.account");

    // Future cache is used for clustered environment improvements (usage of
    // putLocal VS put)
    this.walletFutureCache = new FutureExoCache<>(new Loader<WalletCacheKey, Wallet, WalletRead>() {
      @Override
      public Wallet retrieve(WalletRead read, WalletCacheKey cacheKey) throws Exception {
        if (StringUtils.isBlank(cacheKey.getAddress())) {
          Wallet wallet = CachedAccountStorage.super.getWalletByIdentityId(cacheKey.getIdentityId(), read.contractAddress);
          // The future cache keeps no null: "no wallet" is a value of its own.
          // Identity 0 is the key of a blank address, which keeps its null
          if (wallet == null && cacheKey.getIdentityId() > 0) {
            read.loadedNoWallet = true;
            return new NoWallet();
          }
          return wallet;
        } else {
          return CachedAccountStorage.super.getWalletByAddress(cacheKey.getAddress(), read.contractAddress);
        }
      }
    }, walletCache);
  }

  @Override
  public Wallet getWalletByAddress(String address, String contractAddress) {
    Wallet wallet = this.walletFutureCache.get(new WalletRead(contractAddress), new WalletCacheKey(address));
    return wallet == null ? null : wallet.clone();
  }

  @Override
  public Wallet getWalletByIdentityId(long identityId, String contractAddress) {
    WalletCacheKey cacheKey = new WalletCacheKey(identityId);
    WalletRead read = new WalletRead(contractAddress);
    Wallet wallet = this.walletFutureCache.get(read, cacheKey);
    if (wallet instanceof NoWallet noWallet) {
      // The read whose load found no wallet has just read the database: it
      // answers with that, and the next read of the entry confirms it
      return read.loadedNoWallet || noWallet.isConfirmed() ? null : confirmNoWallet(noWallet, cacheKey, contractAddress);
    }
    return wallet == null ? null : wallet.clone();
  }

  @Override
  public Wallet saveWalletBackupState(long identityId, boolean backupState) {
    Wallet wallet = super.saveWalletBackupState(identityId, backupState);

    // Remove cached wallet
    this.walletFutureCache.remove(new WalletCacheKey(wallet.getAddress()));
    this.walletFutureCache.remove(new WalletCacheKey(wallet.getTechnicalId()));

    return wallet;
  }

  @Override
  public Wallet saveWallet(Wallet wallet, boolean isNew) throws AddressAlreadyInUseException {
    String oldAddress = null;
    if (!isNew) {
      // Retrieve old wallet address
      Wallet oldWallet = getWalletByIdentityId(wallet.getTechnicalId(), null);
      oldAddress = oldWallet == null ? null : oldWallet.getAddress();
    }
    try {
      return super.saveWallet(wallet, isNew);
    } finally {
      // Even when the save fails after its write, as in the read of the saved
      // wallet, the identity must not keep "no wallet"
      evictSavedWallet(wallet.getAddress(), wallet.getTechnicalId(), oldAddress);
    }
  }

  @Override
  public void switchToInternalWallet(long walletId) {
    super.switchToInternalWallet(walletId);

    Wallet wallet = super.getWalletByIdentityId(walletId, null);
    if (wallet != null) {
      // Remove cached wallet for 'hasKeyOnServerSide' property
      this.walletFutureCache.remove(new WalletCacheKey(walletId));
      this.walletFutureCache.remove(new WalletCacheKey(wallet.getAddress()));
    }
  }

  @Override
  public void switchToWalletProvider(long walletId, WalletProvider provider, String newAddress) {
    super.switchToWalletProvider(walletId, provider, newAddress);

    Wallet wallet = super.getWalletByIdentityId(walletId, null);
    if (wallet != null) {
      // Remove cached wallet for 'hasKeyOnServerSide' property
      this.walletFutureCache.remove(new WalletCacheKey(walletId));
      this.walletFutureCache.remove(new WalletCacheKey(wallet.getAddress()));
    }
  }

  @Override
  public void saveWalletBlockchainState(Wallet wallet, String contractAddress) {
    super.saveWalletBlockchainState(wallet, contractAddress);
    long walletId = wallet.getTechnicalId();
    this.walletFutureCache.remove(new WalletCacheKey(walletId));
    this.walletFutureCache.remove(new WalletCacheKey(wallet.getAddress()));
  }

  @Override
  public Wallet removeWallet(long identityId) {
    Wallet wallet = super.removeWallet(identityId);

    // Remove cached wallet
    this.walletFutureCache.remove(new WalletCacheKey(wallet.getAddress()));
    this.walletFutureCache.remove(new WalletCacheKey(wallet.getTechnicalId()));
    return wallet;
  }

  @Override
  public void removeWalletPrivateKey(long walletId) {
    super.removeWalletPrivateKey(walletId);

    Wallet wallet = super.getWalletByIdentityId(walletId, null);
    if (wallet != null) {
      // Remove cached wallet for 'hasKeyOnServerSide' property
      this.walletFutureCache.remove(new WalletCacheKey(walletId));
      this.walletFutureCache.remove(new WalletCacheKey(wallet.getAddress()));
    }
  }

  @Override
  public void saveWalletPrivateKey(long walletId, String content) {
    super.saveWalletPrivateKey(walletId, content);

    this.walletFutureCache.remove(new WalletCacheKey(walletId));

    Wallet wallet = super.getWalletByIdentityId(walletId, null);
    if (wallet != null) {
      // Remove cached wallet for 'hasKeyOnServerSide' property
      this.walletFutureCache.remove(new WalletCacheKey(wallet.getAddress()));
    }
  }

  public void clearCache() {
    walletFutureCache.clear();
  }

  /**
   * Reads the database again for a "no wallet" entry not confirmed yet, met by
   * a read that did not load it. The entry is in the cache by then: a wallet
   * committed before this read is found by it, and one committed after it
   * evicts the entry.
   */
  private Wallet confirmNoWallet(NoWallet noWallet, WalletCacheKey cacheKey, String contractAddress) {
    Wallet wallet = super.getWalletByIdentityId(cacheKey.getIdentityId(), contractAddress);
    if (wallet != null) {
      this.walletFutureCache.remove(cacheKey);
    } else if (!walletAccountDAO.isInTransaction()) {
      // A transaction may not see what was committed since it started
      noWallet.confirm();
    }
    return wallet;
  }

  private void evictSavedWallet(String address, long identityId, String oldAddress) {
    Runnable eviction = () -> {
      this.walletFutureCache.remove(new WalletCacheKey(address));
      this.walletFutureCache.remove(new WalletCacheKey(identityId));
      if (StringUtils.isNotBlank(oldAddress) && !StringUtils.equalsIgnoreCase(oldAddress, address)) {
        this.walletFutureCache.remove(new WalletCacheKey(oldAddress));
      }
    };
    eviction.run();
    // Inside a transaction, a read made before the commit keeps "no wallet" again
    TransactionCallbacks.afterCompletion(eviction);
  }

  /**
   * One read of the cache: the contract address its load uses, and whether the
   * load of this read is the one that found no wallet
   */
  private static final class WalletRead {

    private final String contractAddress;

    private boolean      loadedNoWallet;

    private WalletRead(String contractAddress) {
      this.contractAddress = contractAddress;
    }

  }

}
