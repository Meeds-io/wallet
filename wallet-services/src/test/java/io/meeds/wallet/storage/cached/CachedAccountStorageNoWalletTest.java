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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.web.security.codec.CodecInitializer;

import io.meeds.wallet.dao.WalletAccountBackupDAO;
import io.meeds.wallet.dao.WalletAccountDAO;
import io.meeds.wallet.dao.WalletBlockchainStateDAO;
import io.meeds.wallet.dao.WalletPrivateKeyDAO;
import io.meeds.wallet.model.Wallet;
import io.meeds.wallet.model.WalletCacheKey;
import io.meeds.wallet.service.WalletAccountService;
import io.meeds.wallet.test.BaseWalletTest;

import jakarta.persistence.EntityTransaction;

/**
 * An identity without a wallet is remembered by the cache until a wallet is
 * created for it.
 */
public class CachedAccountStorageNoWalletTest extends BaseWalletTest {

  private ExoCache<WalletCacheKey, Wallet> cache;

  private WalletAccountDAO                 walletAccountDAO;

  private WalletPrivateKeyDAO              privateKeyDAO;

  /** The storage under test, whose database calls are counted */
  private CachedAccountStorage             storage;

  /** Another caller of the same node: the same cache, its own database calls */
  private CachedAccountStorage             writer;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    cache = spy(new ConcurrentFIFOExoCache<>());
    walletAccountDAO = spy(getService(WalletAccountDAO.class));
    privateKeyDAO = spy(getService(WalletPrivateKeyDAO.class));
    storage = newStorage(cache, walletAccountDAO, privateKeyDAO);
    writer = newStorage(cache, getService(WalletAccountDAO.class), getService(WalletPrivateKeyDAO.class));
  }

  @Test
  public void testAMissTakesOneStatementTheNextReadOneMoreAndTheNextOnesNone() {
    assertNull(read());
    // A miss costs the load alone
    verify(walletAccountDAO, times(1)).find(CURRENT_USER_IDENTITY_ID);

    assertNull(read());
    // The first read that finds the entry kept reads the database once more
    verify(walletAccountDAO, times(2)).find(CURRENT_USER_IDENTITY_ID);

    assertNull(read());
    assertNull(read());
    verify(walletAccountDAO, times(2)).find(CURRENT_USER_IDENTITY_ID);
    // Kept on this node: nothing is announced to the others
    verify(cache, never()).put(any(), any());
  }

  @Test
  public void testAWalletSavedBetweenTheMissAndTheNextReadIsSeen() throws Exception {
    assertNull(read());

    createWallet(writer);

    assertEquals(WALLET_ADDRESS_1, read().getAddress());
  }

  @Test
  public void testAWalletCreatedIsSeenAtOnce() throws Exception {
    readUntilConfirmed();

    createWallet(storage);

    assertEquals(WALLET_ADDRESS_1, read().getAddress());
    // The removal a cluster sends to the other nodes, not one of this node only
    verify(cache).remove(new WalletCacheKey(CURRENT_USER_IDENTITY_ID));
    verify(cache, never()).removeLocal(any());
  }

  @Test
  public void testTheRemovalSentByAnotherNodeDropsTheEntry() throws Exception {
    readUntilConfirmed();

    // Another node, with its own cache, creates the wallet and announces it
    ExoCache<WalletCacheKey, Wallet> otherCache = spy(new ConcurrentFIFOExoCache<>());
    createWallet(newStorage(otherCache,
                            getService(WalletAccountDAO.class),
                            getService(WalletPrivateKeyDAO.class)));
    assertNull(read());
    verify(otherCache).remove(new WalletCacheKey(CURRENT_USER_IDENTITY_ID));

    // What the cluster listener of this node does when the removal arrives
    cache.removeLocal(new WalletCacheKey(CURRENT_USER_IDENTITY_ID));
    assertNotNull(read());
  }

  @Test
  public void testAWalletCreatedBeforeTheEntryIsKeptIsSeen() {
    // Committed after the load found none, before its result is in the cache
    createWalletDuringRead(1);

    // This read overlaps the creation
    assertNull(read());
    assertNotNull(read());
    assertNotNull(read());
    assertNotNull(read());
    // The load, the read of the entry, then the load of the wallet, which is kept
    verify(walletAccountDAO, times(3)).find(CURRENT_USER_IDENTITY_ID);
  }

  @Test
  public void testAWalletCreatedAfterTheSecondReadRemovesTheEntry() {
    // Committed after the second read found none
    createWalletDuringRead(2);

    assertNull(read());
    // This read, the second, overlaps the creation
    assertNull(read());
    assertNotNull(read());
  }

  @Test
  public void testAReadInsideATransactionConfirmsNothing() {
    EntityTransaction transaction = transaction();
    transaction.begin();
    try {
      assertNull(read());
      assertNull(read());
      assertNull(read());
    } finally {
      transaction.commit();
    }
    // The load, then one read of the database per later call of the transaction
    verify(walletAccountDAO, times(3)).find(CURRENT_USER_IDENTITY_ID);

    assertNull(read());
    assertNull(read());
    verify(walletAccountDAO, times(4)).find(CURRENT_USER_IDENTITY_ID);
  }

  @Test
  public void testAWalletSavedInsideATransactionRemovesTheEntryAgainAtItsEnd() throws Exception {
    EntityTransaction transaction = transaction();
    transaction.begin();
    try {
      createWallet(writer);
      // A read of another request made before the commit: it can't see the
      // wallet, and keeps "no wallet"
      NoWallet noWallet = new NoWallet();
      noWallet.confirm();
      cache.putLocal(new WalletCacheKey(CURRENT_USER_IDENTITY_ID), noWallet);
    } finally {
      transaction.commit();
    }

    assertNotNull(read());
  }

  @Test
  public void testAWalletWrittenByASaveThatFailsAfterwardsIsSeen() {
    readUntilConfirmed();

    Wallet wallet = newWallet();
    entitiesToClean.add(wallet);
    // The wallet is committed, then its read back fails
    doThrow(new IllegalStateException("Read back failed")).when(privateKeyDAO).findByWalletId(CURRENT_USER_IDENTITY_ID);
    assertThrows(IllegalStateException.class, () -> storage.saveWallet(wallet, true));
    reset(privateKeyDAO);

    assertNotNull(read());
  }

  @Test
  public void testAReadByAddressKeepsNoEntryForAnUnknownAddress() {
    assertNull(storage.getWalletByAddress(WALLET_ADDRESS_2, null));
    assertNull(storage.getWalletByAddress(WALLET_ADDRESS_2, null));
    verify(walletAccountDAO, times(2)).findByAddress(WALLET_ADDRESS_2);

    // A blank address has the key of identity 0, which keeps no entry either
    assertNull(storage.getWalletByIdentityId(0, null));
    assertNull(storage.getWalletByAddress(null, null));
  }

  @Test
  public void testAUserWhoSavesAWalletSeesItAtOnce() {
    WalletAccountService walletAccountService = getService(WalletAccountService.class);
    assertNull(walletAccountService.getWalletByIdentityId(CURRENT_USER_IDENTITY_ID).getAddress());
    assertNull(walletAccountService.getWalletByIdentityId(CURRENT_USER_IDENTITY_ID).getAddress());

    addCurrentUserWallet();

    assertEquals(WALLET_ADDRESS_1, walletAccountService.getWalletByIdentityId(CURRENT_USER_IDENTITY_ID).getAddress());
  }

  private Wallet read() {
    return storage.getWalletByIdentityId(CURRENT_USER_IDENTITY_ID, null);
  }

  /** The miss, then the read that confirms its "no wallet" entry */
  private void readUntilConfirmed() {
    assertNull(read());
    assertNull(read());
  }

  private void createWallet(CachedAccountStorage accountStorage) throws Exception {
    Wallet wallet = newWallet();
    entitiesToClean.add(wallet);
    accountStorage.saveWallet(wallet, true);
  }

  private void createWalletDuringRead(int read) {
    AtomicInteger reads = new AtomicInteger();
    doAnswer(invocation -> {
      Object found = invocation.callRealMethod();
      if (reads.incrementAndGet() == read) {
        createWallet(writer);
      }
      return found;
    }).when(walletAccountDAO).find(CURRENT_USER_IDENTITY_ID);
  }

  private EntityTransaction transaction() {
    return getService(EntityManagerService.class).getEntityManager().getTransaction();
  }

  private CachedAccountStorage newStorage(ExoCache<WalletCacheKey, Wallet> walletCache,
                                          WalletAccountDAO accountDAO,
                                          WalletPrivateKeyDAO walletPrivateKeyDAO) {
    CacheService cacheService = mock(CacheService.class);
    when(cacheService.<WalletCacheKey, Wallet> getCacheInstance("wallet.account")).thenReturn(walletCache);
    return new CachedAccountStorage(cacheService,
                                    accountDAO,
                                    getService(WalletAccountBackupDAO.class),
                                    walletPrivateKeyDAO,
                                    getService(WalletBlockchainStateDAO.class),
                                    getService(CodecInitializer.class));
  }

}
