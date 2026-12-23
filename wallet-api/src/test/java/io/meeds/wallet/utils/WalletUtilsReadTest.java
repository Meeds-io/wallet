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
package io.meeds.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import io.meeds.wallet.model.InitialFundsSettings;

/**
 * Each call reads the text it is given.
 */
public class WalletUtilsReadTest {

  private static final int THREADS    = 16;

  private static final int ITERATIONS = 500;

  @Test
  public void fromJsonStringReadsTheTextOfEachCall() throws Exception {
    List<InitialFundsSettings> settings = List.of(settings("first-holder", "a", 1), settings("second-holder", "b", 2));
    List<String> texts = settings.stream().map(WalletUtils::toJsonString).toList();

    ExecutorService executor = Executors.newFixedThreadPool(THREADS);
    try {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<Void>> results = new ArrayList<>();
      for (int thread = 0; thread < THREADS; thread++) {
        InitialFundsSettings expected = settings.get(thread % settings.size());
        String text = texts.get(thread % texts.size());
        results.add(executor.submit(() -> {
          start.await();
          for (int i = 0; i < ITERATIONS; i++) {
            assertEquals(expected, WalletUtils.fromJsonString(text, InitialFundsSettings.class));
          }
          return null;
        }));
      }
      start.countDown();
      for (Future<Void> result : results) {
        result.get(30, TimeUnit.SECONDS);
      }
    } finally {
      executor.shutdownNow();
    }
  }

  private static InitialFundsSettings settings(String holder, String character, double amount) {
    InitialFundsSettings settings = new InitialFundsSettings();
    settings.setFundsHolder(holder);
    settings.setFundsHolderType("user");
    settings.setRequestMessage(character.repeat(500));
    settings.setEtherAmount(amount);
    settings.setTokenAmount(amount * 10);
    return settings;
  }

}
