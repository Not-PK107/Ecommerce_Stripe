function PrivacyPolicyModal({ Icon, onClose }) {
  return (
    <div
      className="overlay modal-overlay"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <section
        className="checkout-modal privacy-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="privacy-policy-title"
      >
        <div className="drawer-header">
          <div>
            <p className="eyebrow">LAST UPDATED: DECEMBER 7, 2026</p>
            <h2 id="privacy-policy-title">Privacy Policy</h2>
          </div>
          <button
            type="button"
            className="icon-button"
            onClick={onClose}
            aria-label="Close privacy policy"
          >
            <Icon name="close" />
          </button>
        </div>

        <div className="security-policy-content">
          <div className="policy-block">
            <p>
              Catalyst Shop operates this store and website, including all related information,
              content, features, tools, products, and services, to provide you with a curated
              shopping experience (the &ldquo;Services&rdquo;). Catalyst Shop is hosted on{" "}
              <a href="https://catalyst.zoho.com/" target="_blank" rel="noopener noreferrer">
                Zoho Catalyst
              </a>{" "}
              (Slate, AppSail, and DataStore) and processes payments through{" "}
              <a href="https://stripe.com/privacy" target="_blank" rel="noopener noreferrer">
                Stripe
              </a>
              . This Privacy Policy describes how we collect, use, and disclose your personal
              information when you visit, use, or make a purchase using the Services.
            </p>
            <p className="policy-spaced">
              By accessing or using the Services, you acknowledge that you have read this Privacy
              Policy and understand the collection, use, and disclosure of your information as
              described below.
            </p>
          </div>

          <div className="policy-block">
            <h3>Personal Information We Collect or Process</h3>
            <p>
              &ldquo;Personal information&rdquo; means information that identifies or can reasonably
              be linked to you. Depending on how you interact with the Services, we may collect or
              process:
            </p>
            <ul className="policy-list">
              <li>
                <strong>Contact details:</strong> full name, email address, 10-digit contact phone
                number, and delivery address entered during guest checkout.
              </li>
              <li>
                <strong>Payment &amp; financial status:</strong> payment card details are entered
                directly on Stripe Checkout and never touch Catalyst Shop servers. We receive Stripe
                Checkout session identifiers, payment intent IDs, amounts, and payment confirmation
                statuses.
              </li>
              <li>
                <strong>Transaction &amp; bag information:</strong> items added to your bag,
                quantities, order records, and checkout return state.
              </li>
              <li>
                <strong>Browser storage &amp; device data:</strong> local bag items (
                <code>catalyst-shop-cart</code>), saved checkout details (
                <code>catalyst-shop-checkout-details</code>), pending order ID, short-lived catalog
                cache, and standard server request metadata (such as IP address and browser
                headers).
              </li>
            </ul>
          </div>

          <div className="policy-block">
            <h3>Personal Information Sources</h3>
            <ul className="policy-list">
              <li>
                <strong>Directly from you</strong> when you browse, search, add items to your bag,
                or submit guest checkout details.
              </li>
              <li>
                <strong>Automatically through the Services</strong> via browser{" "}
                <code>localStorage</code> and standard HTTPS request metadata.
              </li>
              <li>
                <strong>From our service providers</strong>, specifically Stripe (payment
                confirmation and webhook events) and Zoho Catalyst (hosting and DataStore).
              </li>
            </ul>
          </div>

          <div className="policy-block">
            <h3>How We Use Your Personal Information</h3>
            <ul className="policy-list">
              <li>
                <strong>Provide and fulfil the Services:</strong> display products, keep your bag
                across page reloads, create orders, deduct inventory, and initiate Stripe Checkout.
              </li>
              <li>
                <strong>Security and fraud prevention:</strong> verify Stripe webhook signatures (
                <code>Stripe-Signature</code>), prevent duplicate order confirmation via idempotent
                event records, and protect the Services from abuse.
              </li>
              <li>
                <strong>Communicating with you &amp; legal compliance:</strong> respond to support
                inquiries and comply with applicable laws or valid legal requests. Catalyst Shop
                does not run third-party advertising trackers or sell personal information.
              </li>
            </ul>
          </div>

          <div className="policy-block">
            <h3>How We Disclose Personal Information</h3>
            <p>We disclose personal information only as needed to operate the Services:</p>
            <ul className="policy-list">
              <li>
                <strong>With Zoho Catalyst &amp; Stripe:</strong> Zoho Catalyst hosts the
                storefront, API, and DataStore tables; Stripe processes payments on Stripe-hosted
                Checkout pages.
              </li>
              <li>
                <strong>With your consent or for legal reasons:</strong> when you initiate checkout,
                in connection with a business transfer, or to comply with applicable legal
                obligations and protect the Services and users.
              </li>
            </ul>
          </div>

          <div className="policy-block">
            <h3>Relationship with Zoho Catalyst &amp; Stripe</h3>
            <p>
              Information you submit is transmitted to Zoho Catalyst and Stripe to provide the
              Services. To learn more about how our infrastructure and payment partners handle data,
              review the{" "}
              <a href="https://www.zoho.com/privacy.html" target="_blank" rel="noopener noreferrer">
                Zoho Privacy Policy
              </a>{" "}
              and{" "}
              <a href="https://stripe.com/privacy" target="_blank" rel="noopener noreferrer">
                Stripe Privacy Policy
              </a>
              . Technical security details are documented in our{" "}
              <a
                href="https://github.com/Not-PK107/Ecommerce_Stripe/blob/main/SECURITY.md"
                target="_blank"
                rel="noopener noreferrer"
              >
                SECURITY.md
              </a>
              .
            </p>
          </div>

          <div className="policy-block">
            <h3>Third-Party Websites &amp; Links</h3>
            <p>
              The Services link to external sites operated by third parties (including Stripe
              Checkout, Zoho Catalyst, and Unsplash product imagery). We are not responsible for the
              privacy or security practices of third-party sites; please review their policies
              directly.
            </p>
          </div>

          <div className="policy-block">
            <h3>Children&rsquo;s Data</h3>
            <p>
              The Services are not intended for children under the age of majority in your
              jurisdiction, and we do not knowingly collect, share, or sell personal information of
              individuals under 16 years of age.
            </p>
          </div>

          <div className="policy-block">
            <h3>Security and Retention of Your Information</h3>
            <p>
              No security measures are perfect or impenetrable, and we cannot guarantee absolute
              security. Avoid sending sensitive information over unsecured channels. Browser-stored
              bag and checkout preferences remain in your browser until you clear them; order
              records in DataStore are retained only as needed for fulfilment and transaction logs.
            </p>
          </div>

          <div className="policy-block">
            <h3>Your Rights and Choices</h3>
            <p>
              Depending on where you live, you may have rights to access, delete, correct, or export
              your personal information, as well as to opt out of targeted advertising or sales
              (Catalyst Shop does not sell personal information or serve targeted ads, and honors
              browser{" "}
              <a href="https://globalprivacycontrol.org/" target="_blank" rel="noopener noreferrer">
                Global Privacy Control
              </a>{" "}
              signals). You can also clear your saved bag and checkout details anytime via your
              browser&rsquo;s site storage settings.
            </p>
          </div>

          <div className="policy-block">
            <h3>Complaints, International Transfers &amp; Policy Changes</h3>
            <p>
              Your information may be processed in regions where Zoho Catalyst or Stripe operate
              servers under applicable data-transfer safeguards. We may update this Privacy Policy
              from time to time by updating the &ldquo;Last updated&rdquo; date above. If you have
              concerns, you may contact us or your local data protection authority.
            </p>
          </div>

          <div className="policy-block">
            <h3>Contact</h3>
            <p>
              Should you have any questions about our privacy practices or this Privacy Policy, or
              if you would like to exercise any of the rights available to you, please reach out via
              the{" "}
              <a
                href="https://docs.zohocatalyst.com/help/contact-support.html"
                target="_blank"
                rel="noopener noreferrer"
              >
                Zoho Catalyst Support &amp; Contact page
              </a>{" "}
              or email <a href="mailto:support@zohocatalyst.com">support@zohocatalyst.com</a>.
            </p>
          </div>
        </div>
      </section>
    </div>
  );
}

export default PrivacyPolicyModal;
