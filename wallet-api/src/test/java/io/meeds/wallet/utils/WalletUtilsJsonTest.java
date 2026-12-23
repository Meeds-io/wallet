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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.meeds.wallet.model.ContractDetail;
import io.meeds.wallet.model.InitialFundsSettings;
import io.meeds.wallet.model.RewardBudgetType;
import io.meeds.wallet.model.RewardPeriodType;
import io.meeds.wallet.model.RewardSettings;
import io.meeds.wallet.model.WalletAddressLabel;
import io.meeds.wallet.model.WalletSettings;

/**
 * Reading and writing the wallet settings as JSON: the values read back, and the
 * error messages, which name the class and the kind of failure only.
 */
public class WalletUtilsJsonTest {

  private static final String VALUE = "QZXW-value";

  @Test
  public void walletSettingsAreReadAsWritten() {
    WalletSettings settings = new WalletSettings();
    settings.setDataVersion(3);
    settings.setWalletAddress("0x1234");
    settings.setHasKeyOnServerSide(true);
    settings.setAddresesLabels(Set.of(new WalletAddressLabel(1, 2, "Trésorerie", "0x5678")));

    assertReadAsWritten(settings);
  }

  @Test
  public void initialFundsSettingsAreReadAsWritten() {
    assertReadAsWritten(initialFundsSettings(new InitialFundsSettings()));
  }

  @Test
  public void contractDetailIsReadAsWritten() {
    assertReadAsWritten(new ContractDetail("0x1234", "Meeds", "MEED", "Ξ", 18, 1L, "0x5678", "1000000", "ERC20"));
  }

  @Test
  public void rewardSettingsAreReadAsWritten() {
    assertReadAsWritten(new RewardSettings(RewardPeriodType.MONTH,
                                           "Europe/Paris",
                                           RewardBudgetType.FIXED_PER_POINT,
                                           2.5,
                                           100.5,
                                           true));
  }

  @Test
  public void readFailureNamesTheClassFirstCase() {
    String json = WalletUtils.toJsonString(initialFundsSettings(new InitialFundsSettings()));

    assertReadFailureNamesTheClass(json.substring(0, json.length() - 1), InitialFundsSettings.class, "JsonException");
  }

  @Test
  public void readFailureNamesTheClassSecondCase() {
    String json = WalletUtils.toJsonString(initialFundsSettings(new InitialFundsSettings()))
                             .replace(VALUE, "\\u" + VALUE);

    assertReadFailureNamesTheClass(json, InitialFundsSettings.class, "NumberFormatException");
  }

  @Test
  public void readFailureNamesTheClassThirdCase() {
    assertReadFailureNamesTheClass("{\"requestMessage\":\"" + VALUE + "\",\"etherAmount\":}",
                                   InitialFundsSettings.class,
                                   "ArrayIndexOutOfBoundsException");
  }

  @Test
  public void readFailureNamesTheClassFourthCase() {
    assertReadFailureNamesTheClass("{\"periodType\":\"" + VALUE + "\"}", RewardSettings.class, "IllegalArgumentException");
  }

  @Test
  public void objectThatCannotBeWrittenIsNamedByItsClass() {
    UnwritableSettings unwritable = new UnwritableSettings();
    initialFundsSettings(unwritable);

    IllegalStateException failure = assertThrows(IllegalStateException.class, () -> WalletUtils.toJsonString(unwritable));

    assertThat(failure.getMessage()).contains(UnwritableSettings.class.getName()).endsWith(": IllegalStateException");
    assertThat(printed(failure)).doesNotContain(VALUE.substring(0, 4));
  }

  private static void assertReadAsWritten(Object settings) {
    Object read = WalletUtils.fromJsonString(WalletUtils.toJsonString(settings), settings.getClass());

    assertThat(read).usingRecursiveComparison().isEqualTo(settings);
  }

  private static void assertReadFailureNamesTheClass(String json, Class<?> resultClass, String kind) {
    IllegalStateException failure = assertThrows(IllegalStateException.class,
                                                 () -> WalletUtils.fromJsonString(json, resultClass));

    assertThat(failure.getMessage()).contains(resultClass.getName()).endsWith(": " + kind);
    assertThat(printed(failure)).doesNotContain(VALUE.substring(0, 4));
  }

  private static String printed(Throwable failure) {
    StringWriter printed = new StringWriter();
    failure.printStackTrace(new PrintWriter(printed));
    return printed.toString();
  }

  private static InitialFundsSettings initialFundsSettings(InitialFundsSettings settings) {
    settings.setFundsHolder("root");
    settings.setFundsHolderType("user");
    settings.setRequestMessage(VALUE);
    settings.setEtherAmount(0.5);
    settings.setTokenAmount(20);
    return settings;
  }

  public static class UnwritableSettings extends InitialFundsSettings {

    private static final long serialVersionUID = 1L;

    public String getUnwritable() {
      throw new IllegalStateException("Unreadable property of " + getRequestMessage());
    }
  }

}
