# Generates the ADF UI layer (task flows, JSFF fragments, page definitions, DataBindings.cpx, adfc-config.xml)
# from one spec plus Model\src\...\PinsAppModule.xml, so bindings cannot drift from the application module.
# Run: powershell -NoProfile -File tools\qa\gen-ui.ps1 -Root <repo root>
# Output is committed; re-run after changing the spec or the application module client interface.
param([Parameter(Mandatory=$true)][string]$Root)
$ErrorActionPreference = 'Stop'
$pkg    = 'com.example.pins'
$dc     = 'PinsAppModuleDataControl'
$viewPk = "$pkg.model.views"
$ver    = '12.1.3.0.0'
$pub    = "$Root\ViewController\public_html"
$pdDir  = "$Root\ViewController\src\com\example\pins\view\pageDefs"
foreach ($d in "$pub\fragments", "$pub\WEB-INF\flows", $pdDir) { New-Item -ItemType Directory -Force $d | Out-Null }
Get-ChildItem $pub -Filter *.jsff -Recurse | Remove-Item -Force
Get-ChildItem "$pub\WEB-INF\flows" -Filter *.xml | Remove-Item -Force
Get-ChildItem $pdDir -Filter *.xml | Remove-Item -Force

# ---------- read the AM client interface (the single source of truth for method names and parameter types)
[xml]$am = Get-Content "$Root\Model\src\com\example\pins\model\services\PinsAppModule.xml" -Raw
$ns = New-Object System.Xml.XmlNamespaceManager($am.NameTable); $ns.AddNamespace('b', 'http://xmlns.oracle.com/bc4j')
$methods = @{}
foreach ($m in $am.SelectNodes('//b:ClientInterface/b:Method', $ns)) {
  $ps = @(); foreach ($p in $m.SelectNodes('b:Parameter', $ns)) { $ps += ,@($p.GetAttribute('Name'), $p.GetAttribute('Type')) }
  $methods[$m.GetAttribute('MethodName')] = $ps
}
$voAttrs = @{}
Get-ChildItem "$Root\Model\src\com\example\pins\model\views" -Filter *.xml | ForEach-Object {
  [xml]$v = Get-Content $_.FullName -Raw
  $voAttrs[$v.DocumentElement.GetAttribute('Name')] = @($v.DocumentElement.ChildNodes | Where-Object { $_.LocalName -eq 'ViewAttribute' } | ForEach-Object { $_.GetAttribute('Name') })
}
function Esc([string]$s) { [System.Security.SecurityElement]::Escape($s) }

# ---------- UI spec
function In($k, $label, $kind = 'text', $choices = $null) { @{ k = $k; label = $label; kind = $kind; choices = $choices } }
function Btn($text, $method, $id = $null, $map = $null, $fixed = $null, $render = $null) { @{ text = $text; method = $method; id = $(if ($id) { $id } else { $method }); map = $map; fixed = $fixed; render = $render } }
$policyStatuses = 'QUOTE', 'REFERRED', 'BOUND', 'ACTIVE', 'CANCELLED', 'EXPIRED'
$claimStatuses  = 'OPEN', 'INVESTIGATE', 'SETTLED', 'CLOSED', 'DENIED'
$flows = @(
 @{ id = 'dashboard'; title = 'Dashboard'; auto = @('loadDashboard'); sections = @(
    @{ title = 'Key figures'; buttons = @((Btn 'Refresh' 'loadDashboard')); tables = @(@{ vo = 'DashboardKpiVO'; head = 'Counts' }) },
    @{ title = 'Open tasks'; inputs = @((In 'taskId' 'Task id')); buttons = @((Btn 'Complete task' 'completeTask')); tables = @(@{ vo = 'TaskVO' }) },
    @{ title = 'My notifications'; inputs = @((In 'notificationId' 'Notification id')); buttons = @((Btn 'Mark read' 'markNotificationRead')); tables = @(@{ vo = 'NotificationVO' }) }) },
 @{ id = 'customers'; title = 'Customers and properties'; sections = @(
    @{ title = 'Search'; inputs = @((In 'searchText' 'Name or customer ref')); buttons = @((Btn 'Search' 'searchCustomers')); tables = @(@{ vo = 'CustomerSearchVO' }) },
    @{ title = 'New customer'; render = '#{sessionBean.canCustomerWrite}'; inputs = @((In 'name' 'Full name'), (In 'email' 'Email'), (In 'phone' 'Phone'), (In 'dob' 'Date of birth' 'date')); buttons = @((Btn 'Create customer' 'createCustomer')) },
    @{ title = 'Edit contact details'; render = '#{sessionBean.canCustomerWrite}'; inputs = @((In 'customerId' 'Customer id')); buttons = @((Btn 'Update email and phone (uses the fields above)' 'updateCustomer')) },
    @{ title = 'Add property'; render = '#{sessionBean.canCustomerWrite}'; inputs = @((In 'address' 'Address'), (In 'city' 'City'), (In 'region' 'Region (e.g. EX0)'), (In 'yearBuilt' 'Year built'), (In 'construction' 'Construction' 'choice' @('WOOD', 'BRICK', 'CONCRETE', 'STEEL')), (In 'replacementValue' 'Replacement value'), (In 'floodZone' 'Flood zone' 'bool')); buttons = @((Btn 'Add property (customer id above)' 'addProperty')) },
    @{ title = 'Customer details (customer id above)'; buttons = @((Btn 'Show properties and policies' 'loadCustomerDetails')); tables = @(@{ vo = 'CustomerPropertyVO'; head = 'Properties' }, @{ vo = 'CustomerPolicyVO'; head = 'Policies' }) }) },
 @{ id = 'policies'; title = 'Policies and underwriting'; sections = @(
    @{ title = 'Search'; inputs = @((In 'status' 'Status' 'choice' $policyStatuses), (In 'searchText' 'Policy no. or customer name')); buttons = @((Btn 'Search' 'searchPolicies')); tables = @(@{ vo = 'PolicySearchVO' }) },
    @{ title = 'Quote'; render = '#{sessionBean.canQuote}'; inputs = @((In 'propertyId' 'Property id'), (In 'sumInsured' 'Sum insured'), (In 'deductible' 'Deductible'), (In 'effectiveDate' 'Effective date' 'date')); buttons = @((Btn 'Create quote' 'quote')) },
    @{ title = 'Policy actions'; render = '#{sessionBean.canQuote}'; inputs = @((In 'policyId' 'Policy id'), (In 'newSumInsured' 'New sum insured (endorsement)'), (In 'note' 'Reason or note'));
       buttons = @((Btn 'Bind' 'bindPolicy' 'bindPolicy' $null $null '#{sessionBean.canBind}'), (Btn 'Activate' 'activatePolicy' 'activatePolicy' $null $null '#{sessionBean.canBind}'), (Btn 'Endorse' 'endorsePolicy' 'endorsePolicy' $null $null '#{sessionBean.canPolicyAdmin}'), (Btn 'Renew' 'renewPolicy'), (Btn 'Cancel' 'cancelPolicy' 'cancelPolicy' $null $null '#{sessionBean.canPolicyAdmin}'), (Btn 'Reinstate' 'reinstatePolicy' 'reinstatePolicy' $null $null '#{sessionBean.canPolicyAdmin}')) },
    @{ title = 'Underwriting referral decision (policy id and note above)'; render = '#{sessionBean.canUnderwrite}'; buttons = @((Btn 'Approve referral' 'decideReferral' 'approveReferral' $null @{ approve = 'true' }), (Btn 'Decline referral' 'decideReferral' 'declineReferral' $null @{ approve = 'false' })) },
    @{ title = 'History, documents and letters (policy id above)'; buttons = @((Btn 'Show' 'loadPolicyDetails')); tables = @(@{ vo = 'PolicyEventVO'; head = 'Events' }, @{ vo = 'DocumentVO'; head = 'Documents'; download = 'DocId' }, @{ vo = 'LetterVO'; head = 'Letters' }) },
    @{ title = 'Generate letter (policy id above)'; render = '#{sessionBean.canQuote}'; inputs = @((In 'templateCode' 'Template' 'choice' @('WELCOME', 'RENEWAL', 'CANCEL'))); buttons = @((Btn 'Generate letter' 'generateLetter')) },
    @{ title = 'Upload document (policy id above; text or PDF up to 1 MB)'; render = '#{sessionBean.canQuote}'; upload = $true; buttons = @((Btn 'Store uploaded file' 'uploadDocument')) }) },
 @{ id = 'claims'; title = 'Claims and recoveries'; render = '#{sessionBean.canClaims}'; sections = @(
    @{ title = 'Search'; inputs = @((In 'status' 'Status' 'choice' $claimStatuses), (In 'fraudOnly' 'Fraud flagged only' 'bool')); buttons = @((Btn 'Search' 'searchClaims')); tables = @(@{ vo = 'ClaimSearchVO' }) },
    @{ title = 'First notice of loss'; inputs = @((In 'policyId' 'Policy id'), (In 'lossDate' 'Loss date' 'date'), (In 'description' 'Description')); buttons = @((Btn 'Lodge claim' 'lodgeClaim')) },
    @{ title = 'Claim actions'; inputs = @((In 'claimId' 'Claim id'), (In 'adjusterId' 'Adjuster user id'), (In 'reserve' 'Reserve'), (In 'amount' 'Payment amount'));
       buttons = @((Btn 'Assign' 'assignClaim'), (Btn 'Set reserve' 'setReserve'), (Btn 'Pay' 'payClaim'), (Btn 'Settle' 'settleClaim'), (Btn 'Deny' 'denyClaim'), (Btn 'Close' 'closeClaim'), (Btn 'Flag for fraud review' 'flagFraud')) },
    @{ title = 'Subrogation and salvage recoveries'; inputs = @((In 'recoveryClaimId' 'Claim id'), (In 'kind' 'Kind' 'choice' @('SUBROGATION', 'SALVAGE')), (In 'recoveryExpected' 'Expected amount'), (In 'recoveryId' 'Recovery id'), (In 'recoveryReceipt' 'Amount received'));
       buttons = @((Btn 'Load recoveries' 'loadRecoveries'), (Btn 'Open recovery' 'openRecovery' 'openRecovery' @{ claimId = 'recoveryClaimId'; amount = 'recoveryExpected' }), (Btn 'Record receipt' 'receiveRecovery' 'receiveRecovery' @{ amount = 'recoveryReceipt' })); tables = @(@{ vo = 'RecoveryVO' }) }) },
 @{ id = 'billing'; title = 'Billing, refunds and commissions'; render = '#{sessionBean.canBilling}'; sections = @(
    @{ title = 'Invoices'; inputs = @((In 'status' 'Status' 'choice' @('OPEN', 'PAID', 'OVERDUE'))); buttons = @((Btn 'Search' 'searchInvoices')); tables = @(@{ vo = 'InvoiceSearchVO' }) },
    @{ title = 'Record payment'; inputs = @((In 'invoiceId' 'Invoice id'), (In 'payAmount' 'Amount')); buttons = @((Btn 'Record payment' 'payInvoice' 'payInvoice' @{ amount = 'payAmount' })) },
    @{ title = 'Payment plan'; inputs = @((In 'planInvoiceId' 'Invoice id'), (In 'installments' 'Installments (2-12)'), (In 'planId' 'Plan id (to view)'), (In 'installmentId' 'Installment id (to pay)'));
       buttons = @((Btn 'Create plan' 'createPlan' 'createPlan' @{ invoiceId = 'planInvoiceId' }), (Btn 'Show installments' 'loadInstallments'), (Btn 'Pay installment' 'payInstallment')); tables = @(@{ vo = 'InstallmentVO' }) },
    @{ title = 'Refunds (a different user must approve)'; inputs = @((In 'refundInvoiceId' 'Invoice id'), (In 'refundAmount' 'Amount'), (In 'refundReason' 'Reason'), (In 'refundId' 'Refund id (to decide)'));
       buttons = @((Btn 'Load refunds' 'loadRefunds'), (Btn 'Request refund' 'requestRefund' 'requestRefund' @{ invoiceId = 'refundInvoiceId'; amount = 'refundAmount'; note = 'refundReason' }), (Btn 'Approve' 'decideRefund' 'approveRefund' $null @{ approve = 'true' } '#{sessionBean.canRefundApprove}'), (Btn 'Reject' 'decideRefund' 'rejectRefund' $null @{ approve = 'false' } '#{sessionBean.canRefundApprove}')); tables = @(@{ vo = 'RefundVO' }) },
    @{ title = 'Commissions'; inputs = @((In 'commissionId' 'Commission id')); buttons = @((Btn 'Load commissions' 'loadCommissions'), (Btn 'Accrue for active policies' 'accrueCommissions'), (Btn 'Mark paid' 'payCommission')); tables = @(@{ vo = 'CommissionVO' }) }) },
 @{ id = 'reinsurance'; title = 'Reinsurance and moratoria'; render = '#{sessionBean.canUnderwrite}'; auto = @('loadReinsurance'); sections = @(
    @{ title = 'Treaties and cessions'; buttons = @((Btn 'Refresh' 'loadReinsurance')); tables = @(@{ vo = 'TreatyVO'; head = 'Treaties' }, @{ vo = 'CessionVO'; head = 'Cessions' }, @{ vo = 'MoratoriumVO'; head = 'Moratoria' }) },
    @{ title = 'Cede a policy'; inputs = @((In 'cedePolicyId' 'Policy id'), (In 'treatyId' 'Treaty id')); buttons = @((Btn 'Cede' 'cedePolicy' 'cedePolicy' @{ policyId = 'cedePolicyId' })) },
    @{ title = 'New moratorium'; inputs = @((In 'region' 'Region'), (In 'startDate' 'Start date' 'date'), (In 'endDate' 'End date' 'date'), (In 'moratoriumReason' 'Reason')); buttons = @((Btn 'Add moratorium' 'addMoratorium' 'addMoratorium' @{ note = 'moratoriumReason' })) }) },
 @{ id = 'ledger'; title = 'Financial ledger'; render = '#{sessionBean.canBilling}'; auto = @('loadTrialBalance'); sections = @(
    @{ title = 'Trial balance (all accounts; debits must equal credits)'; buttons = @((Btn 'Refresh' 'loadTrialBalance')); tables = @(@{ vo = 'LedgerBalanceVO' }) },
    @{ title = 'Journal entries for a business record'; inputs = @((In 'refType' 'Reference type' 'choice' @('INVOICE', 'INVOICE_PAYMENT', 'CLAIM_PAYMENT', 'REFUND', 'COMMISSION', 'RECOVERY', 'CESSION')), (In 'refId' 'Reference id')); buttons = @((Btn 'Show entries' 'loadLedgerEntries')); tables = @(@{ vo = 'LedgerEntryVO' }) }) },
 @{ id = 'admin'; title = 'Administration, jobs, audit and reports'; render = '#{sessionBean.admin}'; auto = @('loadAdmin', 'loadJobRuns'); sections = @(
    @{ title = 'Users, permissions and settings'; buttons = @((Btn 'Refresh' 'loadAdmin')); tables = @(@{ vo = 'UserVO'; head = 'Users' }, @{ vo = 'RolePermissionVO'; head = 'Role permissions' }, @{ vo = 'ConfigVO'; head = 'Settings' }) },
    @{ title = 'Create user (set a password afterwards)'; inputs = @((In 'username' 'User name'), (In 'role' 'Role' 'choice' @('ADMIN', 'UNDERWRITER', 'ADJUSTER', 'BILLING', 'AGENT'))); buttons = @((Btn 'Create user' 'createUser')) },
    @{ title = 'Activate or deactivate'; inputs = @((In 'userId' 'User id')); buttons = @((Btn 'Activate' 'setUserActive' 'activateUser' $null @{ active = 'true' }), (Btn 'Deactivate' 'setUserActive' 'deactivateUser' $null @{ active = 'false' })) },
    @{ title = 'Change a setting'; inputs = @((In 'cfgKey' 'Key'), (In 'cfgValue' 'Value')); buttons = @((Btn 'Save setting' 'saveConfig')) },
    @{ title = 'Passwords'; inputs = @((In 'oldPassword' 'My current password' 'secret'), (In 'changeNewPassword' 'My new password' 'secret'), (In 'resetUserId' 'User id (admin reset)'), (In 'newPassword' 'New password for that user' 'secret'));
       buttons = @((Btn 'Change my password' 'changePassword' 'changePassword' @{ newPassword = 'changeNewPassword' }), (Btn 'Reset user password' 'resetPassword' 'resetPassword' @{ userId = 'resetUserId' })) },
    @{ title = 'Batch jobs'; inputs = @((In 'jobName' 'Job' 'choice' @('EXPIRE_POLICIES', 'MARK_OVERDUE', 'RENEWAL_QUOTES', 'FRAUD_SCAN', 'RESERVE_SWEEP', 'LEDGER_CHECK'))); buttons = @((Btn 'Run job' 'runJob'), (Btn 'Show history' 'loadJobRuns')); tables = @(@{ vo = 'JobRunVO' }) },
    @{ title = 'Audit search'; inputs = @((In 'entity' 'Entity'), (In 'outcome' 'Outcome')); buttons = @((Btn 'Search audit' 'searchAudit')); tables = @(@{ vo = 'AuditVO' }) },
    @{ title = 'CSV reports'; reports = @('POLICIES', 'CLAIMS', 'BILLING', 'JOBS') }) }
)

# ---------- helpers
$ndType = @{ 'java.lang.String' = 'java.lang.String'; 'java.util.Date' = 'java.util.Date'; 'java.lang.Boolean' = 'java.lang.Boolean'; 'byte[]' = 'byte[]' }
function NamedData($method, $btn) {
  $s = ''
  foreach ($p in $methods[$method]) {
    $name = $p[0]; $type = $ndType[$p[1]]
    if ($name -eq 'token') { $val = '#{sessionBean.token}' }
    elseif ($btn.fixed -and $btn.fixed.ContainsKey($name)) { $val = $btn.fixed[$name] }
    else { $key = $name; if ($btn.map -and $btn.map.ContainsKey($name)) { $key = $btn.map[$name] }; $val = "#{pageFlowScope.form.values['$key']}" }
    $s += "      <NamedData NDName=`"$name`" NDType=`"$type`" NDValue=`"$(Esc $val)`"/>`n"
  }
  $s
}
function Quote([string]$s) { Esc $s }
$errors = New-Object System.Collections.ArrayList
$cpxPages = @(); $cpxUsages = @()

foreach ($fl in $flows) {
  $id = 0; function NextId($p) { $script:id++; "$p$script:id" }
  $iters = @{}; $trees = @(); $acts = @{}; $body = New-Object System.Text.StringBuilder
  foreach ($sec in $fl.sections) {
    $secRender = if ($sec.render) { " rendered=`"$(Quote $sec.render)`"" } else { '' }
    [void]$body.AppendLine("      <af:panelGroupLayout layout=`"vertical`"$secRender id=`"$(NextId 'g')`">")
    [void]$body.AppendLine("        <af:panelHeader text=`"$(Quote $sec.title)`" id=`"$(NextId 'h')`">")
    if ($sec.inputs -or $sec.upload) {
      [void]$body.AppendLine("          <af:panelFormLayout id=`"$(NextId 'f')`">")
      foreach ($in in $sec.inputs) {
        $val = "#{pageFlowScope.form.values['$($in.k)']}"; $lab = Quote $in.label
        switch ($in.kind) {
          'text'   { [void]$body.AppendLine("            <af:inputText label=`"$lab`" value=`"$val`" columns=`"40`" id=`"$(NextId 'i')`"/>") }
          'secret' { [void]$body.AppendLine("            <af:inputText label=`"$lab`" value=`"$val`" secret=`"true`" columns=`"30`" id=`"$(NextId 'i')`"/>") }
          'date'   { [void]$body.AppendLine("            <af:inputDate label=`"$lab`" value=`"$val`" id=`"$(NextId 'd')`"/>") }
          'bool'   { [void]$body.AppendLine("            <af:selectBooleanCheckbox label=`"$lab`" value=`"$val`" id=`"$(NextId 'c')`"/>") }
          'choice' {
            [void]$body.AppendLine("            <af:selectOneChoice label=`"$lab`" value=`"$val`" unselectedLabel=`"(none)`" id=`"$(NextId 's')`">")
            foreach ($c in $in.choices) { [void]$body.AppendLine("              <af:selectItem label=`"$c`" value=`"$c`" id=`"$(NextId 'o')`"/>") }
            [void]$body.AppendLine("            </af:selectOneChoice>")
          }
        }
      }
      if ($sec.upload) { [void]$body.AppendLine("            <af:inputFile label=`"File`" value=`"#{pageFlowScope.form.values['upload']}`" valueChangeListener=`"#{pageFlowScope.form.fileUploaded}`" id=`"$(NextId 'u')`"/>") }
      [void]$body.AppendLine("          </af:panelFormLayout>")
    }
    if ($sec.buttons) {
      [void]$body.AppendLine("          <af:panelGroupLayout layout=`"horizontal`" id=`"$(NextId 'p')`">")
      foreach ($btn in $sec.buttons) {
        if (-not $methods.ContainsKey($btn.method)) { [void]$errors.Add("flow $($fl.id): button '$($btn.text)' uses unknown AM method $($btn.method)"); continue }
        $acts[$btn.id] = $btn
        [void]$body.AppendLine("            <af:button text=`"$(Quote $btn.text)`" actionListener=`"#{bindings.$($btn.id).execute}`" disabled=`"#{!bindings.$($btn.id).enabled}`"$(if ($btn.render) { ' rendered=`"' + (Quote $btn.render) + '`"' }) id=`"$(NextId 'b')`"/>")
      }
      [void]$body.AppendLine("          </af:panelGroupLayout>")
    }
    foreach ($t in $sec.tables) {
      if (-not $voAttrs.ContainsKey($t.vo)) { [void]$errors.Add("flow $($fl.id): unknown view object $($t.vo)"); continue }
      $inst = "$($t.vo)1"; $iters[$inst] = $t.vo; $trees += $t
      if ($t.head) { [void]$body.AppendLine("          <af:outputText value=`"$(Quote $t.head)`" inlineStyle=`"font-weight:bold`" id=`"$(NextId 'x')`"/>") }
      [void]$body.AppendLine("          <af:table value=`"#{bindings.$inst.collectionModel}`" var=`"row`" rowBandingInterval=`"1`" emptyText=`"No rows to show. Use the button above to load data.`" columnStretching=`"last`" id=`"$(NextId 't')`">")
      foreach ($a in $voAttrs[$t.vo]) { [void]$body.AppendLine("            <af:column headerText=`"$a`" id=`"$(NextId 'k')`"><af:outputText value=`"#{row.$a}`" id=`"$(NextId 'v')`"/></af:column>") }
      if ($t.download) { [void]$body.AppendLine("            <af:column headerText=`"Download`" id=`"$(NextId 'k')`"><af:button text=`"Download`" destination=`"/download?doc=#{row.$($t.download)}`" targetFrame=`"_blank`" id=`"$(NextId 'v')`"/></af:column>") }
      [void]$body.AppendLine("          </af:table>")
    }
    if ($sec.reports) {
      [void]$body.AppendLine("          <af:panelGroupLayout layout=`"horizontal`" id=`"$(NextId 'p')`">")
      foreach ($r in $sec.reports) { [void]$body.AppendLine("            <af:button text=`"Download $r (CSV)`" destination=`"/report?name=$r`" targetFrame=`"_blank`" id=`"$(NextId 'b')`"/>") }
      [void]$body.AppendLine("          </af:panelGroupLayout>")
    }
    [void]$body.AppendLine("        </af:panelHeader>`n      </af:panelGroupLayout>")
  }
  # fragment
  $flowRender = if ($fl.render) { " rendered=`"$(Quote $fl.render)`"" } else { '' }
  $frag = "<?xml version=`"1.0`" encoding=`"UTF-8`" ?>`n<jsp:root xmlns:jsp=`"http://java.sun.com/JSP/Page`" version=`"2.1`" xmlns:f=`"http://java.sun.com/jsf/core`" xmlns:af=`"http://xmlns.oracle.com/adf/faces/rich`">`n  <af:panelGroupLayout layout=`"vertical`"$flowRender id=`"root`">`n    <af:outputText value=`"$(Quote $fl.title)`" inlineStyle=`"font-size:large;font-weight:bold`" id=`"title`"/>`n$($body.ToString())  </af:panelGroupLayout>`n</jsp:root>`n"
  [IO.File]::WriteAllText("$pub\fragments\$($fl.id).jsff", $frag, (New-Object Text.UTF8Encoding($false)))
  # page definition
  $pd = New-Object System.Text.StringBuilder
  [void]$pd.AppendLine("<?xml version=`"1.0`" encoding=`"UTF-8`" ?>`n<pageDefinition xmlns=`"http://xmlns.oracle.com/adfm/uimodel`" version=`"$ver`" id=`"$($fl.id)PageDef`" Package=`"$pkg.view.pageDefs`">`n  <parameters/>`n  <executables>`n    <variableIterator id=`"variables`"/>")
  foreach ($k in ($iters.Keys | Sort-Object)) { [void]$pd.AppendLine("    <iterator Binds=`"$k`" RangeSize=`"25`" DataControl=`"$dc`" id=`"$($k)Iterator`"/>") }
  foreach ($a in $fl.auto) { [void]$pd.AppendLine("    <invokeAction Binds=`"$a`" id=`"invoke_$a`" Refresh=`"always`"/>") }
  [void]$pd.AppendLine("  </executables>`n  <bindings>")
  foreach ($k in ($acts.Keys | Sort-Object)) {
    $btn = $acts[$k]
    [void]$pd.AppendLine("    <methodAction id=`"$k`" RequiresUpdateModel=`"true`" Action=`"invokeMethod`" MethodName=`"$($btn.method)`" IsViewObjectMethod=`"false`" DataControl=`"$dc`" InstanceName=`"$dc.dataProvider`">")
    [void]$pd.Append((NamedData $btn.method $btn))
    [void]$pd.AppendLine("    </methodAction>")
  }
  foreach ($a in $fl.auto) {
    if ($acts.ContainsKey($a)) { continue }
    $btn = @{ id = $a; method = $a; map = $null; fixed = $null }
    [void]$pd.AppendLine("    <methodAction id=`"$a`" RequiresUpdateModel=`"true`" Action=`"invokeMethod`" MethodName=`"$a`" IsViewObjectMethod=`"false`" DataControl=`"$dc`" InstanceName=`"$dc.dataProvider`">")
    [void]$pd.Append((NamedData $a $btn))
    [void]$pd.AppendLine("    </methodAction>")
  }
  $seen = @{}
  foreach ($t in $trees) {
    $inst = "$($t.vo)1"; if ($seen[$inst]) { continue }; $seen[$inst] = $true
    [void]$pd.AppendLine("    <tree IterBinding=`"$($inst)Iterator`" id=`"$inst`">`n      <nodeDefinition DefName=`"$viewPk.$($t.vo)`" Name=`"$($inst)0`">`n        <AttrNames>")
    foreach ($a in $voAttrs[$t.vo]) { [void]$pd.AppendLine("          <Item Value=`"$a`"/>") }
    [void]$pd.AppendLine("        </AttrNames>`n      </nodeDefinition>`n    </tree>")
  }
  [void]$pd.AppendLine("  </bindings>`n</pageDefinition>")
  [IO.File]::WriteAllText("$pdDir\$($fl.id)PageDef.xml", $pd.ToString(), (New-Object Text.UTF8Encoding($false)))
  # bounded task flow
  $tf = "<?xml version=`"1.0`" encoding=`"UTF-8`" ?>`n<adfc-config xmlns=`"http://xmlns.oracle.com/adf/controller`" version=`"1.2`">`n  <task-flow-definition id=`"$($fl.id)-flow`">`n    <default-activity>$($fl.id)</default-activity>`n    <managed-bean id=`"__1`">`n      <managed-bean-name>form</managed-bean-name>`n      <managed-bean-class>$pkg.view.FormBean</managed-bean-class>`n      <managed-bean-scope>pageFlow</managed-bean-scope>`n    </managed-bean>`n    <view id=`"$($fl.id)`">`n      <page>/fragments/$($fl.id).jsff</page>`n    </view>`n    <use-page-fragments/>`n  </task-flow-definition>`n</adfc-config>`n"
  [IO.File]::WriteAllText("$pub\WEB-INF\flows\$($fl.id)-flow.xml", $tf, (New-Object Text.UTF8Encoding($false)))
  $cpxPages += "    <page path=`"/fragments/$($fl.id).jsff`" usageId=`"$($pkg.Replace('.','_'))_view_$($fl.id)PageDef`"/>"
  $cpxUsages += "    <page id=`"$($pkg.Replace('.','_'))_view_$($fl.id)PageDef`" path=`"$pkg.view.pageDefs.$($fl.id)PageDef`"/>"
}

# ---------- main page (shell with navigation and a dynamic region), main page definition
$navs = @(
  @('Dashboard', 'showDashboard', ''), @('Customers', 'showCustomers', ''), @('Policies', 'showPolicies', ' rendered="#{sessionBean.canQuote}"'),
  @('Claims', 'showClaims', ' rendered="#{sessionBean.canClaims}"'), @('Billing', 'showBilling', ' rendered="#{sessionBean.canBilling}"'),
  @('Reinsurance', 'showReinsurance', ' rendered="#{sessionBean.canUnderwrite}"'), @('Ledger', 'showLedger', ' rendered="#{sessionBean.canBilling}"'),
  @('Administration', 'showAdmin', ' rendered="#{sessionBean.admin}"'))
$nb = ''; $trig = @(); $i = 0
foreach ($n in $navs) { $i++; $nb += "              <af:button text=`"$($n[0])`" actionListener=`"#{shell.$($n[1])}`" immediate=`"true`"$($n[2]) id=`"nav$i`"/>`n"; $trig += "nav$i" }
$main = @"
<?xml version="1.0" encoding="UTF-8" ?>
<jsp:root xmlns:jsp="http://java.sun.com/JSP/Page" version="2.1" xmlns:f="http://java.sun.com/jsf/core" xmlns:af="http://xmlns.oracle.com/adf/faces/rich">
  <jsp:directive.page contentType="text/html;charset=UTF-8"/>
  <f:view>
    <af:document title="PINS demo (synthetic data)" id="d1">
      <af:form usesUpload="true" id="f1">
        <af:panelHeader text="PINS property insurance (training system, synthetic data)" id="ph1">
          <f:facet name="toolbar">
            <af:toolbar id="tb1">
$nb              <af:button text="Sign out" action="#{sessionBean.logout}" immediate="true" id="navout"/>
            </af:toolbar>
          </f:facet>
          <af:messages id="m1"/>
          <af:outputText value="Signed in as #{sessionBean.username} (#{sessionBean.role}) | Database: #{sessionBean.connectionStatus}" id="o1"/>
          <af:region value="#{bindings.dynamicRegion1.regionModel}" partialTriggers="$($trig -join ' ')" id="r1"/>
        </af:panelHeader>
      </af:form>
    </af:document>
  </f:view>
</jsp:root>
"@
[IO.File]::WriteAllText("$pub\main.jspx", $main, (New-Object Text.UTF8Encoding($false)))
$mainPd = "<?xml version=`"1.0`" encoding=`"UTF-8`" ?>`n<pageDefinition xmlns=`"http://xmlns.oracle.com/adfm/uimodel`" version=`"$ver`" id=`"mainPageDef`" Package=`"$pkg.view.pageDefs`">`n  <parameters/>`n  <executables>`n    <variableIterator id=`"variables`"/>`n    <taskFlow id=`"dynamicRegion1`" taskFlowId=`"`${shell.dynamicTaskFlowId}`" activation=`"deferred`" xmlns=`"http://xmlns.oracle.com/adf/controller/binding`"/>`n  </executables>`n  <bindings/>`n</pageDefinition>`n"
[IO.File]::WriteAllText("$pdDir\mainPageDef.xml", $mainPd, (New-Object Text.UTF8Encoding($false)))
$cpxPages += "    <page path=`"/main.jspx`" usageId=`"$($pkg.Replace('.','_'))_view_mainPageDef`"/>"
$cpxUsages += "    <page id=`"$($pkg.Replace('.','_'))_view_mainPageDef`" path=`"$pkg.view.pageDefs.mainPageDef`"/>"

# ---------- login page (no data binding needed)
$login = @"
<?xml version="1.0" encoding="UTF-8" ?>
<jsp:root xmlns:jsp="http://java.sun.com/JSP/Page" version="2.1" xmlns:f="http://java.sun.com/jsf/core" xmlns:af="http://xmlns.oracle.com/adf/faces/rich">
  <jsp:directive.page contentType="text/html;charset=UTF-8"/>
  <f:view>
    <af:document title="Sign in - PINS demo" id="d1">
      <af:form defaultCommand="signin" id="f1">
        <af:panelHeader text="Sign in (training system, synthetic data)" id="ph1">
          <af:messages id="m1"/>
          <af:panelFormLayout id="pf1">
            <af:inputText label="User name" value="#{sessionBean.username}" required="true" id="u1"/>
            <af:inputText label="Password" value="#{sessionBean.password}" secret="true" required="true" id="p1"/>
            <af:button text="Sign in" action="#{sessionBean.login}" id="signin"/>
          </af:panelFormLayout>
        </af:panelHeader>
      </af:form>
    </af:document>
  </f:view>
</jsp:root>
"@
[IO.File]::WriteAllText("$pub\login.jspx", $login, (New-Object Text.UTF8Encoding($false)))

# ---------- DataBindings.cpx
$cpx = @"
<?xml version="1.0" encoding="UTF-8" ?>
<Application xmlns="http://xmlns.oracle.com/adfm/application" version="$ver" id="DataBindings" SeparateXMLFiles="false" Package="$pkg.view" ClientType="Generic">
  <definitionFactories>
    <factory nameSpace="http://xmlns.oracle.com/adf/controller/binding" className="oracle.adf.controller.internal.binding.TaskFlowBindingDefFactoryImpl"/>
    <dtfactory className="oracle.adf.controller.internal.dtrt.binding.BindingDTObjectFactory"/>
  </definitionFactories>
  <pageMap>
$($cpxPages -join "`n")
  </pageMap>
  <pageDefinitionUsages>
$($cpxUsages -join "`n")
  </pageDefinitionUsages>
  <dataControlUsages>
    <BC4JDataControl id="$dc" Package="$pkg.model.services" FactoryClass="oracle.adf.model.bc4j.DataControlFactoryImpl" SupportsTransactions="true" SupportsFindMode="true" SupportsRangesize="true" SupportsResetState="true" SupportsSortCollection="true" Configuration="PinsAppModuleLocal" syncMode="Immediate" xmlns="http://xmlns.oracle.com/adfm/datacontrol"/>
  </dataControlUsages>
</Application>
"@
[IO.File]::WriteAllText("$Root\ViewController\src\com\example\pins\view\DataBindings.cpx", $cpx, (New-Object Text.UTF8Encoding($false)))

# ---------- adfc-config.xml (unbounded task flow): beans and the login/main views
$adfc = @"
<?xml version="1.0" encoding="UTF-8" ?>
<adfc-config xmlns="http://xmlns.oracle.com/adf/controller" version="1.2">
  <view id="login">
    <page>/login.jspx</page>
  </view>
  <view id="main">
    <page>/main.jspx</page>
  </view>
  <control-flow-rule id="__1">
    <from-activity-id>login</from-activity-id>
    <control-flow-case id="__2">
      <from-outcome>main</from-outcome>
      <to-activity-id>main</to-activity-id>
    </control-flow-case>
  </control-flow-rule>
  <control-flow-rule id="__3">
    <from-activity-id>main</from-activity-id>
    <control-flow-case id="__4">
      <from-outcome>login</from-outcome>
      <to-activity-id>login</to-activity-id>
    </control-flow-case>
  </control-flow-rule>
  <managed-bean id="__5">
    <managed-bean-name>sessionBean</managed-bean-name>
    <managed-bean-class>$pkg.view.SessionBean</managed-bean-class>
    <managed-bean-scope>session</managed-bean-scope>
  </managed-bean>
  <managed-bean id="__6">
    <managed-bean-name>shell</managed-bean-name>
    <managed-bean-class>$pkg.view.ShellBean</managed-bean-class>
    <managed-bean-scope>session</managed-bean-scope>
  </managed-bean>
</adfc-config>
"@
[IO.File]::WriteAllText("$pub\WEB-INF\adfc-config.xml", $adfc, (New-Object Text.UTF8Encoding($false)))

if ($errors.Count) { $errors | ForEach-Object { Write-Error $_ }; exit 1 }
"flows: $($flows.Count); fragments: $((Get-ChildItem $pub\fragments).Count); page defs: $((Get-ChildItem $pdDir).Count); AM methods bound: $($methods.Count)"
