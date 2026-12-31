<template>
  <v-app>
    <wallet-settings-details
      v-if="displayDetails"
      :wallet-settings="walletSettings"
      :is-space="isSpace"
      :title="detailsTitle"
      :description="detailsDescription"
      :message-digital-key="detailsmessageDigitalKey"
      class="application-body"
      @back="closeDetail" />
    <v-card
      v-else-if="displayed"
      class="application-body"
      flat>
      <v-list>
        <v-list-item>
          <v-list-item-content>
            <v-list-item-title class="title text-title">
              {{ $t('exoplatform.wallet.label.settings.internal') }}
            </v-list-item-title>
          </v-list-item-content>
        </v-list-item>
        <wallet-settings-internal
          :wallet-settings="walletSettings"
          @open-detail="openDetail" />
        <wallet-settings-metamask
          v-if="metamaskFeatureEnabled && !isSpace"
          :wallet-settings="walletSettings"
          @open-detail="openDetail" />
      </v-list>
    </v-card>
    <wallet-notification-alert />
  </v-app>
</template>
<script>
export default {
  data: () => ({
    id: `Wallet${parseInt(Math.random() * 10000)}`,
    walletSettings: {},
    displayed: true,
    displayDetails: false,
  }),
  computed: {
    isSpace() {
      return eXo.env.portal.spaceId !== '' || (this.wallet && this.wallet.spaceId && this.wallet.spaceId !== 0);
    },
    metamaskFeatureEnabled() {
      return this.walletSettings && this.walletSettings.metamaskEnabled;
    }
  },
  created() {
    document.addEventListener('hideSettingsApps', (event) => {
      if (event && event.detail && this.id !== event.detail) {
        this.displayed = false;
      }
    });
    document.addEventListener('showSettingsApps', () => {
      this.displayed = true;
      if (this.isSpace) {
        this.checkWalletInstalled();
      }
    });

    this.$root.$on('wallet-settings-provider-changed', provider => {
      if (provider === 'INTERNAL_WALLET') {
        this.walletUtils.initSettings(this.isSpace)
          .then(() => this.walletSettings = Object.assign({}, window.walletSettings));
      } else {
        this.walletSettings = Object.assign({}, window.walletSettings);
      }
    });

    if (this.isSpace) {
      this.checkWalletInstalled();
    }

    if (window.walletSettings && window.walletSettings.wallet) {
      this.walletSettings = Object.assign({}, window.walletSettings);
      this.$root.$applicationLoaded();
    } else {
      this.settingsReady = this.walletUtils.initSettings(this.isSpace)
        .then(() => {
          this.walletSettings = window.walletSettings && Object.assign({}, window.walletSettings) || {};
        })
        .finally(() => this.$root.$applicationLoaded());
    }
  },
  mounted(){
    if (window.location.href.includes('walletSetting')) {
      window.location.hash='#walletSettingsApp';
      return window.location.href;
    }
  },
  methods: {
    checkWalletInstalled() {
      this.displayed = false;
      this.$spaceService.getSpaceApplications(eXo.env.portal.spaceId)
        .then(applications => {
          this.applications = applications;
          this.displayed = this.applications.some( item => {
            return item.id === 'SpaceWallet';
          });
        });
    },
    openDetail(title, description, messageDigitalKey) {
      document.dispatchEvent(new CustomEvent('displayTopBarLoading'));
      return Promise.all([this.loadWeb3(), this.settingsReady])
        .then(() => {
          // Another settings section may have been opened meanwhile
          if (!this.displayed) {
            return;
          }
          try {
            this.walletUtils.initWeb3(this.isSpace);
          } catch (e) {
            // No wallet configured yet: the detail is where the user sets it up
            if (!String(e).includes(this.constants.ERROR_WALLET_NOT_CONFIGURED)) {
              throw e;
            }
          }
          document.dispatchEvent(new CustomEvent('hideSettingsApps', { detail: this.id }));
          this.detailsTitle = title;
          this.detailsDescription = description;
          this.detailsmessageDigitalKey = messageDigitalKey;
          this.displayDetails = true;
        })
        .catch(error => {
          console.error('Could not open the wallet settings detail', error);
          this.$root.$emit('alert-message', this.$t('exoplatform.wallet.error.errorProceeding'), 'error');
        })
        .finally(() => document.dispatchEvent(new CustomEvent('hideTopBarLoading')));
    },
    loadWeb3() {
      if (!this.web3Ready) {
        // A download that failed for another script of the page calls neither callback here: forget it first
        if (!window.require.defined('SHARED/Web3')) {
          window.require.undef('SHARED/Web3');
        }
        this.web3Ready = new Promise((resolve, reject) => window.require(['SHARED/Web3'], resolve, error => {
          // The loader keeps what it could not load until it is forgotten: the next request then tries again
          window.require.undef('SHARED/Web3');
          reject(error);
        }))
          .catch(error => {
            this.web3Ready = null;
            throw error;
          });
      }
      return this.web3Ready;
    },
    closeDetail() {
      document.dispatchEvent(new CustomEvent('showSettingsApps'));
      this.displayDetails = false;
      window.history.replaceState('', window.document.title, window.location.href.split('#')[0]);
    },
  },
};
</script>