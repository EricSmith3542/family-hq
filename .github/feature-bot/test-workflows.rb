# Checks which jobs can reach a secret or write to GitHub: test-workflows.rb FOLDER
require 'yaml'

folder = ARGV.fetch(0)
$problems = []
def expect(ok, message)
  $problems << message unless ok
end

bot = YAML.load_file("#{folder}/feature-request.yml")
tests = YAML.load_file("#{folder}/tests.yml")
jobs = bot['jobs']

# Anything that hands out a secret, by any name.
secret = /\bsecrets\b/
# Commands that run code from the repository, or from the packages it uses.
project_code = /gradlew|\bnpm\b|\bnpx\b|\bnode\b|\bdocker\b/

expect(bot['permissions'] == {}, 'The bot must start with no permissions.')
[bot, tests].each do |workflow|
  expect(workflow['env'].to_s !~ secret, 'A secret must not be set for a whole workflow.')
end
expect(tests.to_s !~ secret, 'The tests must not use a secret.')
expect(tests['permissions'] == { 'contents' => 'read' }, 'The tests must only read.')

with_secret = jobs.select { |_, job| job.to_s =~ secret }.keys
expect(with_secret == %w[plan build], "Only plan and build may use a secret, not: #{with_secret}")
can_write = jobs.select { |_, job| job['permissions'].to_s.include?('write') }.keys
expect(can_write == %w[publish], "Only publish may write to GitHub, not: #{can_write}")

(with_secret + can_write).uniq.each do |name|
  jobs[name]['steps'].each do |step|
    expect(step['run'].to_s !~ project_code, "#{name} must not run project code: #{step['run']}")
    expect(step['uses'].to_s !~ %r{\A\./}, "#{name} must not use an action from the repository.")
    next unless step['env'].to_s =~ secret
    expect(step['run'].to_s.include?('.github/feature-bot/run-claude.sh'), "#{name} gives a secret to: #{step['name']}")
  end
end

check = jobs['check'] || {}
expect(check['steps'].to_a.any? { |step| step['run'].to_s =~ project_code }, 'The check job must run the checks.')
expect(check['permissions'] == { 'contents' => 'read' }, 'The check job must only read.')
expect(check['environment'].nil?, 'The check job must not use an environment, which can hold secrets.')
expect(check.to_s !~ /\bgithub\.token\b/, 'The check job must not use the GitHub token.')

jobs.each do |name, job|
  job['steps'].each do |step|
    next unless step['uses'].to_s.start_with?('actions/checkout@') && name != 'publish'
    expect(step.dig('with', 'persist-credentials') == false, "#{name} must not keep the GitHub token.")
  end
end

# Caches saved by a run on main are used by later test runs.
expect(bot['cache-mode'] == 'none', 'The bot must have no access to caches.')
jobs.each do |name, job|
  expect(job.fetch('cache-mode', 'none') == 'none', "#{name} must have no access to caches.")
  job['steps'].each do |step|
    uses_cache = step['uses'].to_s.start_with?('actions/cache') ||
      step['with'].to_h.any? { |key, value| key.include?('cache') && value.to_s != 'false' }
    expect(!uses_cache, "#{name} must not use a cache: #{step['uses']}")
  end
end
# Caches from a pull request stay with it, so the tests may use them. Other events differ.
expect(tests[true].keys == %w[pull_request push] && tests[true]['push'] == { 'branches' => ['main'] },
       'Check who can read the caches before the tests run on other events.')
expect(([tests] + tests['jobs'].values).none? { |part| part['cache-mode'].to_s.include?('write') },
       'The tests must not ask for more access to caches than GitHub gives them.')

# GitHub reads commands in a log, so text that Claude wrote stays out of it.
expect(jobs['report'].to_s !~ /\btee\b/, 'report must not show the result in the log.')

# The results in the pull request come from GitHub's record of each step.
results = %w[server web browser]
expect(check['outputs'] == results.to_h { |id| [id, "${{ steps.#{id}.outcome }}"] }, 'The results must be step outcomes.')
publish = jobs['publish']['steps'].map { |step| step['env'] }.compact.first || {}
results.each do |id|
  expect(publish["#{id.upcase}_CHECK"].to_s.include?("needs.check.outputs.#{id}"), "publish must use the #{id} result of the check job.")
end

warn($problems)
exit($problems.empty?)
